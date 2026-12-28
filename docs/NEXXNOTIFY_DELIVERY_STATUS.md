# Delivery status: what nexxnotify must provide

nexxauth tells its tenants whether each code or link reached the person:
`SENT` (a provider accepted it), `DELIVERED` (the provider confirmed it) or
`FAILED` with a reason. nexxauth never names a provider or shows provider error
text, so nexxnotify translates every provider's reports into the small
vocabulary below. Two ways in, used together:

1. **Push (main path).** nexxnotify calls nexxauth as soon as a status changes.
2. **Pull (safety net).** nexxauth asks `GET /sends/{id}` for anything still
   `SENT`, in case a push was lost: after 1, 2, 5, 15 and 30 minutes, then hourly
   and every 3 hours, for up to 24 hours after sending.

Either one alone works; with both, a report arrives within seconds and is never
lost. Until nexxnotify ships either, notifications simply stay `SENT`.

## Vocabulary

Per send result (one receiver on one channel):

| `status` | Meaning | Final |
|---|---|---|
| `queued` | Accepted by nexxnotify, not yet handed to a provider | no |
| `sent` | Accepted by the provider | no |
| `delivered` | The provider confirmed delivery (SMS delivery receipt; email accepted by the recipient's mail server) | yes |
| `failed` | Not delivered; `error_code` says why | yes |

`error_code` when `failed`:

| `error_code` | Use for |
|---|---|
| `invalid_recipient` | Number or address does not exist, hard bounce, landline, malformed |
| `blocked` | Carrier or spam filter blocked it, recipient opted out or complained |
| `expired` | Phone off or out of reach until the provider gave up |
| `undeliverable` | Any other failure (nexxauth also treats unknown codes this way) |

A final status never changes. If a provider reports `delivered` and later
something else, keep `delivered`. `error` (free text, the provider's wording) may
be included for nexxnotify's own logs; nexxauth ignores it.

Mapping hints for common providers:

- **SMS DLRs** (Twilio status callbacks, Africa's Talking delivery reports and
  others): delivered → `delivered`; undelivered or failed → `failed`, mapping
  the provider's code to `invalid_recipient`, `blocked` or `expired` where it
  says so, else `undeliverable`. For Twilio, 30003 means `expired`, 30004 and
  30007 mean `blocked`, and 30005 and 30006 mean `invalid_recipient`.
- **Email** (SES or SendGrid events): Delivery or delivered → `delivered`. A
  permanent bounce → `failed`/`invalid_recipient`. A complaint or spam report →
  `failed`/`blocked`. Transient bounces are not final: stay `sent` until the
  provider gives up, then `failed`/`expired`.
- Providers that never report: leave the result at `sent`.

## 1. Push: nexxnotify calls nexxauth

Endpoint: `POST /integrations/nexxnotify/delivery-status` on nexxauth.

Body (JSON, one result per call):

```json
{
  "type": "send.status",
  "send_id": "the id nexxnotify returned from POST /send",
  "tenant_id": "the tenant_id nexxauth sent with POST /send",
  "channel": "sms",
  "receiver": "+250788000000",
  "status": "delivered",
  "error_code": null,
  "occurred_at": "2026-12-25T10:00:03Z"
}
```

`send_id`, `tenant_id` and `status` are required. nexxauth only applies a report
whose `tenant_id` and `channel` match the send it recorded, so a report can never
touch another tenant's notification.

Headers:

```
Content-Type: application/json
X-Nexxnotify-Timestamp: 1798188003            (Unix seconds, now)
X-Nexxnotify-Signature: v1=<hex HMAC-SHA256(secret, timestamp + "." + body)>
```

- The HMAC covers the exact body bytes sent. `secret` is shared with nexxauth's
  `NEXXNOTIFY_CALLBACK_SECRET`.
- Timestamps more than 5 minutes off are refused, so keep clocks in sync.
- To rotate the secret, nexxauth accepts several secrets (comma-separated) and
  nexxnotify may send several signatures: `v1=<new>, v1=<old>`.

Answers:

| HTTP | Meaning | nexxnotify should |
|---|---|---|
| 204 | Accepted (also for unknown sends and repeats) | stop |
| 400 | Authentic but malformed body | stop and log: retrying will not help |
| 401 | Bad or stale signature | check the secret and clock; retry later |
| 404 | Callbacks are not enabled on this nexxauth | stop sending callbacks |
| 5xx, timeout | nexxauth unavailable | retry with backoff (e.g. 10 s, 1 m, 5 m, 30 m, 2 h) |

Delivery is at least once. Repeats, and reports arriving out of order, are
harmless.

Configuration on nexxnotify's side: per API client (nexxauth is one), a callback
URL and the shared secret.

## 2. Pull: `GET /sends/{id}`

Authenticated like the other endpoints nexxauth calls (its signed bearer token
and/or `X-Api-Key`). Answers with the same shape as `POST /send`, with the
latest status per result:

```json
{
  "id": "send id",
  "status": "completed",
  "results": [
    { "receiver": "+250788000000", "channel": "sms", "status": "failed",
      "error_code": "expired", "error": "provider text, ignored by nexxauth" }
  ]
}
```

- `404` means an unknown send: nexxauth stops asking about it. So does `405`
  while the endpoint does not exist yet.
- A `5xx` or timeout means nexxauth tries again later.
- Keep sends queryable for at least 24 hours.

## What nexxauth does with it

- Records the status on the notification. Tenants read it with
  `GET /{slug}/organisations/{id}/notifications`; `completedAt` says when it
  became final.
- Sends the tenant's webhook endpoints subscribed to `NOTIFICATIONS` `NOTIFICATION_DELIVERED` or
  `NOTIFICATION_FAILED`, with `failureCode` and `failureReason` in nexxauth's
  words, so a tenant can offer another channel when an SMS does not arrive.
