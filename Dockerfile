FROM eclipse-temurin:21-jdk-alpine

WORKDIR /app

COPY src ./src

RUN mkdir -p out data && \
    find src -name "*.java" > sources.txt && \
    javac -d out @sources.txt && \
    rm sources.txt

ENV HOST=0.0.0.0
ENV COOKIE_SECURE=true

EXPOSE 8080

CMD ["java", "-cp", "out", "Main"]
