FROM public.ecr.aws/amazoncorretto/amazoncorretto:21-al2023-headless
WORKDIR /app
COPY target/fx-ms.jar app.jar
USER 65534:65534
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
