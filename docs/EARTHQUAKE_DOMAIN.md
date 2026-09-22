# Earthquake Domain Model

## Purpose

The `Earthquake` domain model represents an earthquake event inside the
application independently of external providers such as AFAD or USGS.

Provider-specific response models must be converted to this domain model
before being used by the application.

## Fields

| Field | Type | Required | Description |
|---|---|---|---|
| `sourceEventId` | `String` | Yes | Event identifier assigned by the data provider |
| `occurredAt` | `Instant` | Yes | Earthquake occurrence time represented in UTC |
| `latitude` | `double` | Yes | Latitude in decimal degrees |
| `longitude` | `double` | Yes | Longitude in decimal degrees |
| `depthKm` | `double` | Yes | Earthquake depth in kilometers |
| `magnitude` | `double` | Yes | Reported earthquake magnitude |
| `magnitudeType` | `String` | No | Magnitude scale/type such as ML or Mw |
| `place` | `String` | No | Human-readable location description |
| `source` | `EarthquakeSource` | Yes | External provider from which the event originated |

## Validation Rules

The domain model rejects invalid values during construction.

- `sourceEventId` must not be null or blank.
- `occurredAt` must not be null.
- `source` must not be null.
- Latitude must be finite and between `-90` and `90`.
- Longitude must be finite and between `-180` and `180`.
- Depth must be finite and greater than or equal to `0`.
- Magnitude must be a finite number.
- Negative magnitude values are allowed because they can be valid on
  earthquake magnitude scales.
- `magnitudeType` and `place` are optional.

## Time Representation

Earthquake occurrence times are stored as `java.time.Instant`.

Using `Instant` provides an unambiguous UTC-based representation and prevents
the domain model from depending on local time zones.

External providers are responsible for converting their own date/time formats
to `Instant` before creating an `Earthquake`.

## Event Identity Strategy

The primary identity of an earthquake event is the combination of:

```text
source + sourceEventId