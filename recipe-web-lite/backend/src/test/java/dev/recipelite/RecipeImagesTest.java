package dev.recipelite;

import java.io.ByteArrayInputStream;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecipeImagesTest {
    private final S3Client s3 = mock(S3Client.class);
    private final RecipeImages images = new RecipeImages("test-bucket", s3);

    @Test
    void readsOnlyTheDerivedObjectKey() {
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0x01};
        when(s3.getObject(org.mockito.ArgumentMatchers.<Consumer<GetObjectRequest.Builder>>any())).thenAnswer(call -> {
            GetObjectRequest.Builder builder = GetObjectRequest.builder();
            call.<Consumer<GetObjectRequest.Builder>>getArgument(0).accept(builder);
            GetObjectRequest request = builder.build();
            assertEquals("test-bucket", request.bucket());
            assertEquals("recipes/miso.jpg", request.key());
            return response("image/jpeg", jpeg.length, jpeg);
        });
        assertArrayEquals(jpeg, images.getJpeg("miso"));
    }

    @Test
    void rejectsOversizedAndNonJpegData() {
        byte[] html = {0x3c, 0x68, 0x3e};
        when(s3.getObject(org.mockito.ArgumentMatchers.<Consumer<GetObjectRequest.Builder>>any()))
                .thenReturn(response("image/jpeg", RecipeImages.MAX_BYTES + 1L, html))
                .thenReturn(response("image/jpeg", html.length, html));
        for (int attempt = 0; attempt < 2; attempt++) {
            var failure = assertThrows(ResponseStatusException.class, () -> images.getJpeg("miso"));
            assertEquals(HttpStatus.NOT_FOUND, failure.getStatusCode());
        }
    }

    @Test
    void mapsS3PermissionFailureToServiceUnavailable() {
        when(s3.getObject(org.mockito.ArgumentMatchers.<Consumer<GetObjectRequest.Builder>>any()))
                .thenThrow(S3Exception.builder().statusCode(403).build());
        var failure = assertThrows(ResponseStatusException.class, () -> images.getJpeg("miso"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
    }

    private static ResponseInputStream<GetObjectResponse> response(String type, long length, byte[] bytes) {
        var metadata = GetObjectResponse.builder().contentType(type).contentLength(length).build();
        return new ResponseInputStream<>(metadata, new ByteArrayInputStream(bytes));
    }
}
