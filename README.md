# Earthquake Notification System

A personal earthquake monitoring and notification system built with Java and Spring Boot.

## Technologies

- Java 21
- Spring Boot 4.1.0
- Maven
- Spring Web MVC
- Bean Validation
- Spring Boot Actuator

## Requirements

- JDK 21

A separate Maven installation is not required because the project includes Maven Wrapper.

## Build and test

### Windows

```powershell
.\mvnw.cmd clean verify
```

### macOS and Linux

```bash
./mvnw clean verify
```

## Run the application

### Windows

```powershell
.\mvnw.cmd spring-boot:run
```

### macOS and Linux

```bash
./mvnw spring-boot:run
```

The application runs on port `8080` by default.

## Health check

```http
GET http://localhost:8080/actuator/health
```

Expected response:

```json
{
  "status": "UP"
}
```

## Security

Tokens, passwords, chat IDs, service account keys, and other credentials must never be committed to the repository. Sensitive values must be provided through environment variables or a secret-management service.