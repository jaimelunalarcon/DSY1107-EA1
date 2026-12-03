FROM public.ecr.aws/amazoncorretto/amazoncorretto:21-al2023-headless
WORKDIR /app
COPY target/kafka-admin-ms.jar app.jar
USER 65534:65534
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
