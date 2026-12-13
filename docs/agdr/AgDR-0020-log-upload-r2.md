# Log upload after the user confirms, to a Cloudflare R2 bucket in the EU

**Ticket**: #162
**Date**: 2026-12-13
**Status**: accepted (PR for #162). It comes from the same v1.1.0 design as [AgDR-0019](AgDR-0019-usage-counts-aptabase.md).

## Context

- Today "Send logs" builds a masked zip and opens the share sheet. No server takes part. The zip reaches the owner through the user's mail or chat app, so it arrives with the user's name or address.
- The owner's rule: logs leave the phone only after the user confirms.
- The owner's picks of 2026-12-11:
  - The server is a Cloudflare Worker with an R2 bucket in the EU jurisdiction.
  - An upload stays 30 days.
  - After a drive with a problem, a notification asks, with "Send", "Always send" and "Not now".
  - N3: only a drive with a crash or an error starts the question.
  - N4: "Always send" turns the switch on at once, with no dialog.
  - N5: automatic uploads may use any network.
  - N6: the app shows the upload code after a send. This changes the round-1 pick, which showed "Sent" only.
- `LogMasker` hides the VIN, `CarUUID`, `PhoneUUID`, serial numbers, MAC addresses, the phone's own name, phone numbers, e-mail addresses, and Wi-Fi names and passwords.
- The masked zip is still personal data. It keeps the car's `ProjectID` (which can identify one car, `docs/protocol.md`), the car's `CarName`, the IP addresses on the car link, the phone maker and model, the car make and model, the time zone, the time of each session, and the app's own logcat lines.
- The log folder holds at most 64 MiB, in files of 4 MiB.

## Options Considered

| Option | Cost | Abuse protection with no secret in the APK | Kept how long | Privacy fit |
|--------|------|--------------------------------------------|---------------|-------------|
| **A. Cloudflare Worker and R2 bucket, EU jurisdiction** (the owner's pick) | 0 inside the free tiers: 10 GB-month, 1 million writes a month, 100,000 Worker requests a day | Size limit, zip check, rate limit for each IP address, daily cap, random upload code, no read or list route | 30 days, by a lifecycle rule | The stored object stays in the EU by guarantee. No name or address comes with the logs. Cloudflare is a US company and acts as processor. |
| B. The user's own mail or chat app (today) | 0 | Not needed for an endpoint. The mailbox needs a spam filter. | As long as each service keeps it | The message ties the logs to a name or address. The service may store it outside the EU. |
| C. Sentry, EU region, the zip as an attachment | 0 on the Developer plan: 1 GB of attachments | The DSN is public by design. An abuser can use up the 1 GB, and a deletion gives no quota back. | 30 days by plan | The Sentry SDK collects device data by default, which the allow-list rule does not permit. |

A was picked for these reasons:

- The logs come with no name and no address. With B, each zip comes with the sender's identity.
- R2's EU jurisdiction guarantees that the stored objects stay in the EU.
- The lifecycle rule deletes each upload with no action of the owner.
- The app needs no SDK. The upload is one request with `HttpsURLConnection`.

B stays as the second choice in the "Send logs" dialog.

## Decision

### The server (`server/log-drop/`)

- One Cloudflare Worker and one R2 bucket, made with `--jurisdiction eu`. A lifecycle rule deletes each object 30 days after the upload.
- `POST /v1/logs` takes the zip as the body. Any other method or path answers `404`. There is no read, list or delete route.
- Checks: `Content-Length` is present and at most 25 MiB. The body starts with the zip signature. The stream stops at the limit. The headers `X-Consent-Version` and `X-Consent-Kind` hold known values.
- Limits: 3 uploads in 60 seconds for one IP address. A daily cap of 200 uploads and 300 MiB for all users. A Durable Object holds the daily counters. Above the Free plan's request limit, the route fails closed.
- The answer is `201` with `code` and `expires`.
- The upload code is 80 random bits, written as 16 characters of Crockford base32 in 4 groups, for example `7KQ2-M9XD-4TPA-W1RZ`. The Worker makes it. It is the object's key.
- Object metadata: the consent version, the consent kind (`once` or `always`), the upload time and the app version. No IP address and no `User-Agent`.
- The Worker writes no request log.

### When the app asks

1. A car session ends, and its log has a crash mark or an error line.
2. The app posts one notification: "Hopscreen had a problem. Send the logs (4 MB) to the developer?" It shows the real size.
3. The actions are "Send", "Always send" and "Not now".
4. "Send" uploads this one time. "Not now" does nothing.
5. "Always send" turns on the switch "Send logs after a problem" at once and uploads. It opens no dialog.
6. With the switch on, the app uploads after each drive with a problem and asks nothing.

Rules:

- The expanded text of the notification states what goes, where it goes, that it is deleted after 30 days, and how to turn "Always send" off. The Settings switch has the same summary.
- The app posts no notification during a car session, as AgDR-0012 rules for the update notice.
- The app asks at most once a day. It makes at most one automatic upload a day.
- Without the notification permission the app cannot ask. It then uploads only when the switch is on.
- The "Send logs" link on Home stays. Its dialog offers "Send to the developer" and "Share another way".

### What goes, and how

- The masked copies of the log files that changed since the last upload, and `metadata.json`. At most 25 MiB. Above that, the newest files go first.
- Before the first upload, `LogMasker` also hides `ProjectID`. Then the upload holds no value that AgDR-0019 calls a car ID. `CarName` and the car-link IP addresses stay, and the privacy page says so.
- Job id 3603 is one-shot, not persisted, with a 1-hour backoff. It needs a network of any type, for "Send" and for automatic uploads.
- The job waits while a car session is active. A waiting upload ends after 3 days.

### After a send

- The notification changes to "Sent. Upload code: 7KQ2-M9XD-4TPA-W1RZ", with a "Copy" action.
- An automatic upload posts a quiet "Logs sent" notification with its code, so the user sees each upload.
- The app keeps no delete token and has no "Delete sent logs" row.
- To delete an upload early, the user mails its code to the project's privacy address. The owner deletes the object with that key. The lifecycle rule deletes every upload after 30 days anyway.
- The bug report template asks for the upload code, so the owner finds the right logs.

### Settings and build

- Settings, group "Privacy", gets the switch "Send logs after a problem". The default is off.
- `BuildConfig.LOG_DROP_URL` comes from a Gradle property, once for each flavor. An empty address hides the question, the switch and "Send to the developer". The share sheet then works as today. v1.1.0 has no `play` address.
- The app logs each upload with its consent kind and consent version, the same values as the object metadata.

## Consequences

- **Consent from one tap (pick N4).** GDPR consent must be informed (Article 4(11)). With no dialog, the notification's expanded text, the Settings summary and the privacy page carry the information. A regulator may find one tap on a notification not informed enough for a standing permission. The owner decided. A dialog can come later with no change to the server.
- **Mobile data (pick N5).** An automatic upload can use up to 25 MiB of mobile data, at most once a day, also while roaming. The notification states the size.
- **The code on screen (pick N6).** A user who kept the code can ask for deletion, even after removing the app. Only the code finds an upload. The code does not let anyone read an upload, because the server has no read route.
- **Where the data passes.** The Worker runs in the Cloudflare location nearest the user, which can be outside the EU. Only the stored object has the EU guarantee. EU-only processing needs Cloudflare's Regional Services, a paid add-on (not verified).
- **Setup facts to check (not verified).** R2 may ask for a payment method before the free tier works. The lifecycle rule docs do not mention jurisdiction buckets. The Free plan gives 10 ms of CPU time for one request. The build ticket for the server tests each of these. A bucket's jurisdiction cannot change after the bucket exists.
- **A lifecycle rule acts within about 24 hours** of expiry, so an upload can live 31 days.
- **Abuse.** The rate limit binding counts for each Cloudflare location, and its count is approximate. The daily cap is the hard limit. With 300 MiB a day for 31 days, the bucket holds about 9 GiB, inside the free 10 GB-month. Above the cap, the app offers the share sheet.
- **The masker can miss something.** Then personal data reaches the owner. The user allowed the upload, the upload has no name, and the server deletes it after 30 days. The owner works on a local copy and deletes it when the issue closes.
- **One more service.** The owner makes the Cloudflare account, turns on R2, makes the EU bucket and its lifecycle rule, and deploys the Worker. The owner also makes the project mail address that the privacy page names.
- Code comments that become false change in the same pull requests: `DeveloperToolsScreen.kt`, `NoPublicCopyTest.kt` ("Send logs is the one way out"), and the first comment of `data_extraction_rules.xml`.
- **Google Play (#21).** The Data safety form must declare crash logs and diagnostics as collected and optional. Deletion: by the upload code, and after 30 days in any case.
- **Rollback.** Build without the address, or delete the Worker route. The app then offers the share sheet only.

## Artifacts

- Ticket #162, and the v1.1.0 build tickets that follow it
- Cloudflare R2 data location (jurisdictions): <https://developers.cloudflare.com/r2/reference/data-location/>
- Cloudflare R2 object lifecycles: <https://developers.cloudflare.com/r2/buckets/object-lifecycles/>
- Cloudflare Workers limits: <https://developers.cloudflare.com/workers/platform/limits/>
- Cloudflare R2 pricing (free tier): <https://developers.cloudflare.com/r2/pricing/>
- Cloudflare Workers rate limit binding: <https://developers.cloudflare.com/workers/runtime-apis/bindings/rate-limit/>
- Sentry pricing and attachments: <https://sentry.io/pricing/>, <https://docs.sentry.io/platforms/android/enriching-events/attachments/>
- To come: `server/log-drop/` (the Worker, its config, its tests and its README), the log upload code in the app, and the privacy page
