# helsemelding-message-generator

An application with scheduler(s) for producing fake outgoing messages in dev to the following kafka topic(s):
- `helsemelding.dialog.out` (dialog message in JSON format) — used by [helsemelding-outbound-processing-service](https://github.com/navikt/helsemelding-outbound-processing-service)
- `helsemelding.dialog.out.xml` (dialog message in XML format) — **disabled**, kept for reference

## Outgoing dialog messages (JSON)

JSON messages are published to `helsemelding.dialog.out` and conform to the `OutgoingDialogMessage` schema
from `helsemelding-json-schema`. Data is loaded from the following resource files:
- `messages.txt` — message texts
- `patient-idents.txt` — patient identifiers
- `provider-ids.txt` — provider UUIDs

### Types of JSON dialog messages published

Each message is randomly one of the following:

| Outcome | Probability | Description |
|---|---|---|
| Valid message | 70% | Valid `OutgoingDialogMessage` with `sourceSystem` header |
| Invalid JSON | 10% | Body is not valid JSON |
| Invalid structure | 10% | Body is valid JSON but not `OutgoingDialogMessage` |
| Missing header | 10% | Valid `OutgoingDialogMessage` without the `sourceSystem` header |

Messages include an attachment with 50% probability.

## Outgoing dialog messages (XML) — disabled

XML message generation is currently disabled (`enabled = false` in `application.conf`).
It is implemented using a template (`dialogMessage.xml`) and substituting certain properties with random values.
The XML is published to `helsemelding.dialog.out.xml`.

## Dialog message documentation

Documentation for initial request and follow-up request can be found [here](https://sarepta.helsedir.no/standard/Dialogmelding/1.0;profile=1). 
To read more about other types of messages see [Samhandling i pasientforløp](https://sarepta.helsedir.no/tema/Samhandling%20i%20pasientforl%C3%B8p).

## Incoming messages

Incoming messages are messages that EPJ sends to NAV.
In order to test the incoming message flow, the application also produces incoming messages.

### Incoming messages (EDI 2.0)

Incoming EDI 2.0 messages are generated from `incomingMessage.xml` and sent to NHN using EDI Adapter.
The sender and receiver HER-ids are swapped compared with outgoing messages.
Messages include 1-3 attachments from `attachment.xml` with 50% probability.

### Incoming messages (EDI 1.0)

Incoming EDI 1.0 messages use the same `incomingMessage.xml` template.
They are posted as `application/xml` to the Inbound Message Service (`POST /api/v1/messages`).
The first scheduled message includes a PDF, and later messages alternate between including and omitting it.
Each dialog text contains a unique test reference to avoid duplicate rejection.

### Configuration

Relevant configuration for adjusting the frequency and toggling schedulers on/off.
The EDI 1.0 scheduler is disabled by default.

| Property | Description                        | Type     |
|----------|------------------------------------|----------|
| topic    | Topic name                         | String   |
| enabled  | Toggle scheduler on/off            | Boolean  |
| interval | How often scheduler sends messages | Duration |

## Dynamic scheduler configuration

The service exposes endpoints for dynamic configuration of the schedulers:

### Get scheduler status

`GET /scheduler/status`

Returns the current state of all schedulers.

Example request:
```
curl https://<host>/scheduler/status
```

Example response:
```json
{
    "xmlDialogMessages": {
        "enabled": false,
        "interval": "PT5M",
        "lastRunAt": null
    },
    "jsonDialogMessages": {
        "enabled": true,
        "interval": "PT5M",
        "lastRunAt": "2026-08-14T13:00:00Z"
    },
    "incomingMessages": {
        "enabled": true,
        "interval": "PT5M",
        "lastRunAt": "2026-08-14T12:55:00Z"
    },
    "edi1IncomingMessages": {
        "enabled": false,
        "interval": "PT5M",
        "lastRunAt": null
    }
}
```

### JSON dialog message scheduler

| Endpoint | Description |
|---|---|
| `POST /scheduler/json-dialog-messages/start` | Enable JSON message generation |
| `POST /scheduler/json-dialog-messages/stop` | Disable JSON message generation |
| `POST /scheduler/json-dialog-messages/interval/{seconds}` | Update interval (positive integer) |

### XML dialog message scheduler

| Endpoint | Description |
|---|---|
| `POST /scheduler/xml-dialog-messages/start` | Enable XML message generation |
| `POST /scheduler/xml-dialog-messages/stop` | Disable XML message generation |
| `POST /scheduler/xml-dialog-messages/interval/{seconds}` | Update interval (positive integer) |

### Incoming message scheduler

| Endpoint | Description |
|---|---|
| `POST /scheduler/incoming-messages/start` | Enable incoming message generation |
| `POST /scheduler/incoming-messages/stop` | Disable incoming message generation |
| `POST /scheduler/incoming-messages/interval/{seconds}` | Update interval (positive integer) |

### Incoming EDI 1.0 message scheduler

| Endpoint | Description |
|---|---|
| `POST /scheduler/incoming-edi1-messages/start` | Enable EDI 1.0 message generation |
| `POST /scheduler/incoming-edi1-messages/stop` | Disable EDI 1.0 message generation |
| `POST /scheduler/incoming-edi1-messages/interval/{seconds}` | Update interval (positive integer) |

## Generating messages on demand

The service exposes endpoints for generating messages on demand.
GET requests accept a `count` query parameter (default: 1, max: 100) and wait one second between messages.
POST always sends exactly one message.

| Endpoint | Description |
|---|---|
| `GET /generate/json-dialog-messages?count={count}` | Generate JSON dialog messages |
| `POST /generate/json-dialog-messages` | Publish one valid JSON dialog message of the requested type |
| `GET /generate/xml-dialog-messages?count={count}` | Generate XML dialog messages |
| `GET /generate/incoming-messages?count={count}` | Generate incoming messages |
| `GET /generate/incoming-edi1-messages?count={count}` | Generate incoming EDI 1.0 messages |

### POST: one typed JSON dialog message

Send a JSON object with `Content-Type: application/json`. All fields are optional.
`patientIdent` and `message` strings are used as-is.
`providerId` must be a UUID string and is published in lowercase, hyphenated form.
A `null` override is treated as omitted.

| Field | Default when omitted |
|---|---|
| `type` | `PATIENT_REQUEST` |
| `patientIdent` | A random entry from `patient-idents.txt` |
| `providerId` | A random entry from `provider-ids.txt` |
| `message` | `This is a test message from Nav` |

Supported `type` values are case-sensitive: `MEETING_INVITATION_2`, `PATIENT_REQUEST`, and `NAV_INFORMATION`.
Send `{}` to use all defaults. The default text applies only to POST; GET and scheduled messages still use random text from `messages.txt`.

```http
POST /generate/json-dialog-messages HTTP/1.1
Content-Type: application/json

{"type":"NAV_INFORMATION","providerId":"a4716d8f-2910-42f8-bd88-3182b06ec9b8","message":"Please confirm the test appointment."}
```

POST calls the publisher once with a valid message, the `sourceSystem` header, and no attachment.
It returns `200 OK` with `Published 1 JSON dialog message.` after the call.
