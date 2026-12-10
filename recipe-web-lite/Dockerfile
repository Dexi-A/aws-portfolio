
# Stage 1: Frontend build
FROM node:22-bookworm-slim@sha256:be979e5523c76fa4d5ca4ebd3099078f220aa47ec39c48ad5b5df9314debd6eb AS frontend-build

WORKDIR /work/frontend

RUN node --version && npm --version

COPY frontend/package.json frontend/package-lock.json ./

RUN npm ci

COPY frontend/ ./

RUN npm run build

RUN ls -lh /work/frontend/dist/


# Stage 2: Backend build
FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS backend-build

WORKDIR /work

RUN mvn --version

COPY backend/ ./backend/
COPY database/migration/ ./database/migration/

COPY --from=frontend-build /work/frontend/dist/ ./frontend/dist/

RUN mvn -B -f /work/backend/pom.xml clean package


# Stage 3: Runtime
FROM eclipse-temurin:21-jre-jammy@sha256:a8bff88f760e87e0c8844f8461f807c203fd5e8f78c951c843024647e965eaf5 AS runtime

WORKDIR /app

RUN groupadd --gid 10001 appgroup \
    && useradd --uid 10001 --gid 10001 \
        --no-create-home --shell /usr/sbin/nologin appuser

COPY --from=backend-build /work/backend/target/recipe-web-lite.jar /app/recipe-web-lite.jar

ADD https://truststore.pki.rds.amazonaws.com/ap-northeast-1/ap-northeast-1-bundle.pem /app/rds-ca.pem

RUN chmod 444 /app/recipe-web-lite.jar /app/rds-ca.pem

USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/recipe-web-lite.jar"]
