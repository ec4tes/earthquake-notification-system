# Code Standards

This document defines the basic coding standards used in the Earthquake Notification System.

## Naming Conventions

### Packages

- Package names must use lowercase letters.
- Package names should be meaningful and domain-oriented.
- Underscores should not be used.

Examples:

```text
com.ec4tes.earthquake.notification
com.ec4tes.earthquake.persistence.repository
com.ec4tes.earthquake.client.afad
### Classes

- Class names must use `PascalCase`.
- Class names should clearly describe their responsibility.

Examples:

```java
EarthquakeService
AfadClient
TelegramNotificationService
EarthquakeRepository

### Variables

- Variable names must use `camelCase`.
- Variable names should be descriptive and easy to understand.
- Single-letter names should be avoided unless the scope is very small and obvious.

Examples:

```java
earthquakeResponse
minimumMagnitude
maximumDistanceKm
## Exception Handling

### General Rules

- Exceptions must not be silently ignored.
- Catch the most specific exception possible.
- Avoid catching generic `Exception` unless there is a clear reason.
- Error messages should explain what operation failed.
- Secrets such as tokens, chat IDs or authorization values must never appear in exception messages or logs.

### Custom Exceptions

Use meaningful custom exceptions for application-specific failures.

Examples:

```java
AfadClientException
TelegramClientException
NotificationException