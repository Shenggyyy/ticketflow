FROM eclipse-temurin:21.0.10_7-jre-jammy
WORKDIR /app
COPY --chown=10001:10001 target/ticketflow.jar /app/app.jar
COPY --chown=10001:10001 infra/healthcheck.sh /app/healthcheck.sh
RUN chmod 0555 /app/healthcheck.sh
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC"
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=6 \
    CMD timeout 4 /app/healthcheck.sh
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
