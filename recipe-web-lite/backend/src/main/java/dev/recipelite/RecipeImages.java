package dev.recipelite;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Component
class RecipeImages implements AutoCloseable {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Logger log = LoggerFactory.getLogger(RecipeImages.class);
    private final String bucket;
    private final Optional<S3Client> client;

    @Autowired
    RecipeImages(@Value("${recipe.s3.bucket}") String bucket, @Value("${recipe.s3.region}") String region) {
        this(bucket, bucket.isBlank() ? null : S3Client.builder()
                .region(Region.of(region))
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(2))
                        .socketTimeout(Duration.ofSeconds(3)))
                .overrideConfiguration(config -> config
                        .apiCallAttemptTimeout(Duration.ofSeconds(3))
                        .apiCallTimeout(Duration.ofSeconds(5)))
                .build());
    }

    RecipeImages(String bucket, S3Client client) {
        this.bucket = bucket;
        this.client = Optional.ofNullable(client);
    }

    boolean enabled() {
        return client.isPresent();
    }

    byte[] getJpeg(String id) {
        try (var stream = client.orElseThrow().getObject(request -> request.bucket(bucket).key("recipes/" + id + ".jpg"))) {
            Long size = stream.response().contentLength();
            if (size == null || size < 3L || size > MAX_BYTES
                    || !"image/jpeg".equalsIgnoreCase(stream.response().contentType())) {
                stream.abort();
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }

            byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
            if (bytes.length != size || bytes[0] != (byte) 0xff || bytes[1] != (byte) 0xd8
                    || bytes[2] != (byte) 0xff) {
                stream.abort();
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            return bytes;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            log.atWarn().addKeyValue("upstreamStatus", ex.statusCode()).log("image_upstream_failed");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } catch (SdkException | IOException ex) {
            log.atWarn().addKeyValue("failureType", ex.getClass().getSimpleName()).log("image_upstream_failed");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void close() {
        client.ifPresent(S3Client::close);
    }
}
