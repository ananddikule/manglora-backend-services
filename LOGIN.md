# Manglora authentication

Java 17. Keep the two Gradle projects side by side. The main service owns shared-entities and every Liquibase migration. Add new shared entities under com.janmeterai.service.shared. Never edit an applied migration. Append a new file to db.changelog-master.yaml.

Start the main service first with ./gradlew bootRun. Spring datasource overrides are SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD. Use an isolated database for development. The initial Super Admin is seeded once. Rotate the temporary password before exposing the service. Use the account API to rotate the password so existing sessions are revoked.

The notification service requires MANGLORA_DB_USER and MANGLORA_DB_PASSWORD. Set MANGLORA_DB_URL to the same PostgreSQL database as the main service. Use a read-only database role. Set SERVER_PORT=8081 if both services run locally. To override the shared directory, pass -PmangloraSharedDir=/absolute/path/to/shared-entities to Gradle.

## JWT API

Spring Boot listens on port 8080 unless SERVER_PORT overrides it. Provide MANGLORA_JWT_SECRET as Base64 for at least 32 random bytes. Without it a random key is generated on each launch. All replicas must share the same signing key. Keep secrets out of version control.

All routes below are relative to the `/manglora-service` context path and accept JSON.

- `POST /api/auth/register` takes `fullName`, `mobile`, `email` and `password`. The app confirms the password locally. The server generates a permanent internal username for directory and booking references. The initial 202 response contains only an OTP challenge.
- `POST /api/auth/register/verify` completes registration as an `APP_USER` and returns a session. See [Registration](REGISTRATION.md) for the temporary developer OTP settings, expiry and resend rules.
- `POST /api/auth/login` takes `username` (alias `identifier`) and `password`. Use an email address or mobile number. Email matching ignores case. Indian numbers work as ten local digits, with 91 or with +91. The API rejects ambiguous matches. Existing account usernames still work, including staff and provider usernames. Generated customer handles cannot be used to sign in.

Successful verification and login return `accessToken`, `expiresAt`, `refreshToken`, `refreshExpiresAt` and `user`. Both expiration times are Unix seconds. `X-Device-Name` is an optional display label. Each sign-in creates a separate session, including repeated sign-ins from the same model.

The access JWT lasts up to 15 minutes. Send Authorization with Bearer followed by the JWT for protected calls. GET /api/auth/me returns the current user. POST /api/auth/refresh accepts a JSON object with refreshToken, without a bearer header. Save the new refresh token immediately after each successful response. Sessions expire 30 days after sign-in, regardless of rotation. The server stores SHA-256 digests and locks the session row during rotation. Presenting any previously consumed token invalidates that entire session. Never retry a refresh request with a consumed token. If a rotation response is lost, a fresh login may be required.

Android persists only the encrypted refresh token, using AES-GCM with an Android Keystore key. Foreground validation renews shortly before expiry. After process restart, Android exchanges the saved credential and reloads the account. Requests share a renewal lock and retry a rejected access JWT once.

### Signed-in devices

- `GET /api/auth/sessions` lists one entry per active installation for the caller, with the current device first. Each entry includes `sessionCount` and the latest activity across the group. The ID, sign-in and expiry belong to the calling session on this device and to the most recent sign-in on other devices.
- `DELETE /api/auth/sessions/{id}` uses a live session ID from that list to end the caller’s active sessions on that installation. An expired, revoked or foreign ID has no effect.
- `POST /api/auth/logout` ends the calling session and earlier sessions on the same installation. A delayed logout request leaves a subsequent login intact. Offline sign-out clears local credentials but cannot guarantee remote revocation. Remove that device from another signed-in device if necessary.

The server groups sessions by account and the installation UUID recorded at sign-in. It never groups by model name or IP. A reinstall can create a separate entry. Records without an installation ID remain separate. Changing account credentials invalidates previous sessions and issues a new pair. Deactivation invalidates every session. Deploy the main service before installing the new client.

An `APP_USER` can change their own contact details and password with `POST /api/client/account`. Send the bearer token and a JSON body containing `currentPassword` plus one or more of `email`, `mobile` and `newPassword`. An omitted or empty new password leaves the password unchanged. A replacement must differ from the current password and contain at least 8 characters and at most 72 UTF-8 bytes. Local ten-digit numbers receive the same +91 prefix as at signup. Client full names and usernames are fixed at creation. Success returns the updated user and a fresh token pair, revoking all previous sessions. Invalid or unchanged input returns 400, an incorrect current password returns 403 and duplicate contact details return 409.

GET /api/users is available to ADMIN and SUPER_ADMIN. Only SUPER_ADMIN can POST /api/users or PUT /api/users/{id}. SUPER_ADMIN and ADMIN can POST /api/auth/account to change their own fullName, username, email, mobile or newPassword. Every change requires currentPassword. Both tokens are replaced and other sessions end. WhatsApp and SMTP settings are device-local. ADMIN can view non-secret details and only SUPER_ADMIN can change them. Roles are SUPER_ADMIN, ADMIN, EVENT_MANAGER, APP_USER and SERVICE_PROVIDER. A second SUPER_ADMIN cannot be created. Hall, Photographer, Mehendi, Decorator, Caterer and Makeup Artist profiles sync to the backend. Other service profiles and bookings remain local to the Android device. Profile linking for SERVICE_PROVIDER is pending.

Both Android variants use http://192.168.0.103:8080/manglora-service for LAN testing. MangloraApi declares the api/ prefix on each route. Set BASE_URL in network/RequestHandler.java. Use HTTPS before production.

Run ./gradlew test bootJar in each service. Automated tests use isolated H2 databases. The PostgreSQL partial unique index has an H2 equivalent for tests.

## Login history

Deploy the main service before installing the updated Android APK. Liquibase migration 004 creates login_history and imports existing device sessions. Previously deleted sessions and previous failed attempts cannot be reconstructed.

All roles can review their own history from Signed-in devices. Super Admin can inspect a user through Users → Login history. The Android app checks for subsequent sign-ins on foreground session validation, approximately once a minute. Warnings are in-app only. A new installation or changed IP does not prove who signed in.

- GET /api/auth/history?page=0 returns the caller's history, newest first, 25 rows per page.
- GET /api/users/{id}/history?page=0 is restricted to Super Admin.
- Both history routes accept `?grouped=true&page=0` for up to 25 device summaries with activity, active session, failed attempt, report and token reuse counts. The summary ID is its latest event ID.
- Use `?device={summaryId}&page=0` on the same route for that installation’s individual events, 25 per page. Keep the same summary ID when fetching older pages so subsequent sign-ins do not shift the results. The original ungrouped history remains available.
- POST /api/auth/history/{id}/report flags another entry belonging to the caller and revokes its session if active.

Session duration includes idle time. Last activity includes background API validation, recorded at most once every 30 seconds. An offline local logout cannot immediately update the server. The server records the connection IP, which may be a proxy address. The installation UUID is randomly generated and excluded from Android backup. Failed attempts are recorded only for known accounts. History remains until account deletion or explicit database cleanup. Choose a retention policy before production.

## Customer Explore

An authenticated `APP_USER` can request the full city directory or a single service.

```http
GET /manglora-service/api/explore?city=Omerga&state=Maharashtra
GET /manglora-service/api/explore?city=Omerga&state=Maharashtra&service=HALL
```

`city` is required. Supply `state` when known. Omit `service` for the mixed feed used by Explore and Favourites. The server trims the service key and accepts either case. Blank or unknown service keys return HTTP 400.

| Menu | Service key | Menu | Service key |
| --- | --- | --- | --- |
| Hall | `HALL` | Photographer | `PHOTOGRAPHER` |
| Mehendi | `MEHENDI` | Decorators | `DECORATORS` |
| Caterers | `CATERERS` | Makeup artist | `MAKEUP_ARTIST` |
| Bride and groom | `BRIDAL_SERVICES` | DJ and sound | `DJ` |
| Florists | `FLORISTS` | Tent providers | `TENT` |
| Furniture | `FURNITURE` | Transportation | `TRANSPORTATION` |
| Accommodation | `ACCOMMODATION` | Cakes | `CAKES` |
| Desserts | `DESSERTS` | Event anchors | `EVENT_ANCHORS` |
| Printing | `PRINTING_SERVICES` | Firecrackers | `FIRECRACKER_SERVICES` |

HTTP 200 returns a JSON array of active public listings. A category can return `[]` in a city that still has other services. Only an empty mixed feed disables service navigation. Android ranks results locally using the selected address and public provider pins. The customer's exact coordinates stay on the device for this request.

Both feeds include `cover` and `avatar` strings. Empty strings indicate missing images. The avatar uses the business logo or profile photo. Resolve a `photo:<UUID>` reference with the authenticated profile photo endpoint. Load HTTPS references without the API credentials. Demo listings can also reference bundled artwork. `packageCount` counts distinct published packages after visibility filtering and is zero for services without packages. The ordered `offerings` list contains up to 12 distinct public labels, using the service's primary chips or visible offering names when its published service list is empty.

PostgreSQL migrations `056-explore-card-media.sql` and `058-explore-portfolio.sql` backfill all 18 service types and update the compact listings on subsequent profile writes. A public portfolio photo can fill in for a missing cover. The feed query reads compact references without fetching image bytes or complete profiles.

When `mediaResolved` is true, empty image fields are intentional. Older listings may omit this flag or return false. Android checks incomplete listings against the public profile only for visible cards, caches just the two references and retries failed loads on pull-to-refresh.

Cache each city, state and service combination separately. Send the previous `ETag` in `If-None-Match` for that combination. On HTTP 304 reuse the existing listings and recalculate distances if the user's pin changed.

## Customer profiles

An authenticated `APP_USER` can open a listing with
`GET /manglora-service/api/explore/{service}/{id}?city=Omerga&state=Maharashtra`.
Use the service key, UUID and city from the listing. State is optional. The response
contains `id`, `service`, `demo`, `contactVisible` and the published profile under `data`. Prices,
packages and galleries follow each service's profile structure. Internal remarks,
private documents, hidden records and device-local file references are excluded.
An inactive, missing or out-of-area profile returns HTTP 404.

### Provider contact visibility

The customer profile and each provider in `GET /api/cart` include a server-controlled
`contactVisible` flag. Until approval the server masks mobile and WhatsApp numbers
as `98******10`. Treat a missing flag as false. The shared city feed never grants contact access.

On `POST /api/dashboard/bookings`, select an active app client and a provider.
Send the client's account UUID in `clientId`, the matching username in `client` and
the provider assignment UUID in `linkId`. Omit `clientId` for a manual contact.
The signed-in client can see numbers only for the assigned service and provider
profile while a matching booking is `CONFIRMED` or `COMPLETED`. Declined, pending,
cancelled and unassigned bookings grant no access. Re-fetch the profile after a change.

Migration `057-booking-client.sql` leaves existing bookings unlinked. A Super Admin
can link a client once on an open booking using
`PUT /api/dashboard/bookings/{id}/client?clientId={clientUUID}&expected=PENDING`.
For an already confirmed booking use `expected=CONFIRMED`. The server checks
the current status and preserves the original contact label.

## Customer cart

Each authenticated `APP_USER` has a cart of specific catalogue selections. Send the exact group name, item ID and any variant ID shown by the current public profile. URL-encode the query values. A cake design with a selectable weight uses a separate variant ID for each weight.

```http
PUT /manglora-service/api/cart/CAKES/{id}?group=Packages&itemId=p0
PUT /manglora-service/api/cart/CAKES/{id}?group=Cake%20designs&itemId=d0&variantId=w00
GET /manglora-service/api/cart
DELETE /manglora-service/api/cart/CAKES/{id}?group=Cake%20designs&itemId=d0&variantId=w00
```

`PUT` and `DELETE` both return HTTP 204. A repeated addition preserves the original entry. Removing an already absent or withdrawn selection is safe. Both requests require a provider UUID, service key, nonblank `group` and `itemId`. Omit `variantId` for selections without a variant. Unknown service keys or malformed requests return HTTP 400. Adding a missing, hidden, unavailable or mismatched selection returns HTTP 404.

Use `GET /manglora-service/api/cart?summary=true` for the badge and selection buttons. It returns only the service key, provider ID and active selections for each group.

`GET` returns an array grouped by provider across cities. Each group has `service`, `id`, `name`, `city`, `address`, current public profile `data` and an `items` array of `{group,itemId,variantId}` selections. Resolve prices using the current profile. Count all entries in the `items` arrays for the cart badge. Unavailable items are omitted, including any group with no remaining items. Cart changes do not reserve stock or dates.

The migration retains earlier provider-only entries separately for rollback. Customers must choose their own service, item or package before it can appear in the current cart.

## Private customer photos

Only the signed-in `APP_USER` can read or replace their own portrait. `GET /api/client/photo` returns a JPEG with `Cache-Control: no-store`, or 204 if no photo has been saved.

1. Request `POST /api/client/photo/challenge` for a single-use `id`, a random `turn` (`LEFT` or `RIGHT`) and a `blinkFirst` flag. A new attempt replaces the previous challenge for the same session.
2. Android checks the movements locally and asks the customer to approve the final frame. Only that square JPEG (160–1024 pixels per side, up to 512 KiB) is sent to `PUT /api/client/photo/{id}` within three minutes. The server validates the file and re-encodes the pixels to discard metadata. Success returns 204. A 409 means the customer must repeat the camera check.

This API checks session ownership and challenge freshness. It cannot independently confirm the camera movements and must never confer verified identity or account access.

## Profile photos

Admins can upload one JPEG with `POST /api/profile-photos/{service}/{profileId}`. Send the image as the raw `image/jpeg` request body, up to 2 MiB, 16 million pixels and 8,192 pixels per edge. Each upload returns HTTP 201 with a new `id`. Store `photo:<id>` in the matching profile's photo album or images list. A draft may use its assigned UUID before the profile is first saved.

Authenticated clients fetch `GET /api/profile-photos/{id}` with an image accept header. Customers can retrieve a photo only while its original profile is active and the image appears in the public profile. Removing that reference or hiding the album revokes customer access. Admins can retrieve uploads and providers can access photos for linked profiles. A missing or inaccessible image returns HTTP 404.

## Hall directory

Admin and Super Admin can list, read and create venues at `/api/halls`. Only Super Admin can update or delete an existing venue. Send the last version in the PUT body or DELETE version query parameter. Reopen a venue after HTTP 409 to avoid overwriting another edit.

Liquibase 005 creates hall_profiles. Migration 006 loads ten fictional Omerga venues with five plans each when the omerga-demo context is active. This is the default for local development. Set MANGLORA_LIQUIBASE_CONTEXTS=production before initial startup to omit the fixtures. Changing the context later will not delete previously loaded data. Treat applied SQL as immutable.

The profile contains the fields, services, albums and images used by the Android editor. Mock art is bundled with the app. Device content URIs reference local files only. Map links are approximate area searches. Names, availability, facilities, package prices and contact numbers are examples only.

### Incremental Hall directory

POST /api/halls/sync accepts a JSON object mapping cached venue UUIDs to versions. Send an empty object on first use. Each response has changed (up to six full profiles), removed (deleted UUIDs) and more (boolean). Apply the changes and repeat with the new version map while more is true. GET /api/halls remains available to earlier clients.

## Photographer directory

Admin and Super Admin can use GET and POST at `/api/photographers`, GET at `/api/photographers/{id}` and POST at `/api/photographers/sync`. The sync contract matches Hall. Keep revision maps separate for each directory. Super Admin can PUT a profile with its current version and DELETE at `/api/photographers/{id}?version=n`. Refresh after a 409 conflict.

Migration 008 creates photographer_profiles. Migration 009 seeds ten fictional Omerga studios and fifty packages under the omerga-demo context. Google Maps links cover approximate areas. Sample illustrations are bundled and device media URIs remain local.

## Hall option catalog

Liquibase 010 seeds 207 choices in 25 groups. On startup, unlinked hall profiles are matched by group and normalized label. Existing selections and custom labels are retained. The application increments a hall revision when its stored data changes. The hall_option_links table indexes selected values. Profile JSON retains the exact spaces and events to which each value belongs.

Admin and Super Admin can GET /api/halls/options and POST a reusable choice such as `{"group":"Venue types","label":"Lake house"}` to the same route. Explicit additions are shared immediately, even if the draft is later discarded. Typed categories are added on successful profile save. Workflow choices such as availability status remain fixed. Deleting a venue removes its links and leaves shared options available.

## Photographer option catalog

Liquibase 011 seeds 92 choices in 10 groups. The startup backfill links existing studios to photographer_options through photographer_option_links. Each package keeps its own item IDs, event assignments and crew counts.

Admin and Super Admin can GET /api/photographers/options or POST a reusable option such as `{"group":"Events","label":"Outdoor vows"}`. New event and portfolio style chips are shared when added. Typed shoot names, equipment and product categories, and pricing units are shared on profile save. Service group names remain fixed.

## Mehendi artists

Admin and Super Admin can list and create profiles at `/api/mehendi`, read a profile at `/api/mehendi/{id}`, POST cached revisions to `/api/mehendi/sync` and GET or POST `/api/mehendi/options`. Only Super Admin can PUT a profile with its current version or DELETE it with the version query parameter.

Migration 012 creates the profile, option and selection tables with 139 presets across 18 groups. Custom categories, designs, styles, product categories and events can be shared. A design belongs to its parent category, for example `{"group":"Service/Bridal/Design","label":"Lotus vines"}`. Design variants, guest pricing tiers, hourly rates and package quantities remain specific to each artist.

Migration 013 adds ten fictional Omerga artists with five packages each under the omerga-demo context. Maps point to approximate areas. The illustrations and rates are examples. Locally selected photos stay on the device.

## Decorators

Admin and Super Admin can list and create profiles at `/api/decorators`, read a profile at `/api/decorators/{id}`, POST revisions to `/api/decorators/sync` and GET or POST `/api/decorators/options`. Only Super Admin can PUT a profile with its current version or DELETE it with the version query parameter.

Migration 014 seeds 147 options in 18 groups. Custom chips are shared when added. New theme names and typed event names are shared on profile save. Inventory, theme references, quantities and function assignments remain specific to the decorator. Migration 015 adds ten fictional Omerga studios under the omerga-demo context. Maps link to approximate areas. Prices and illustrations are examples. Device media URIs remain local.

## Caterers

Admin and Super Admin can list and create profiles at `/api/caterers`, read a profile at `/api/caterers/{id}`, POST cached revisions to `/api/caterers/sync` and GET or POST `/api/caterers/options`. Only Super Admin can PUT a profile with its current version or DELETE it with the version query parameter.

Migration 016 creates the profile, catalog and selection tables and seeds 195 options in 25 groups. Custom categories, cuisines and counter dishes are shared when added. Saved dishes are grouped under their category, for example `{"group":"Dish/Faral","label":"Chakli"}`. Plate limits, required items, guest counts and meal rate overrides remain specific to the profile.

Migration 017 seeds ten fictional Omerga caterers under the omerga-demo context. Each includes five plate options and two event packages. Prices and bundled illustrations are examples. Map links point to approximate areas. Device media URIs stay local.

## Makeup artists

Admin and Super Admin can list and create profiles at `/api/makeup-artists`, read a profile at `/api/makeup-artists/{id}`, POST cached revisions to `/api/makeup-artists/sync` and GET or POST `/api/makeup-artists/options`. Only Super Admin can PUT a profile with its current version or DELETE it with the version query parameter.

Migration 018 seeds 103 options across 13 groups. Custom event names, brands, techniques, regional looks and service names are shared. Each studio retains its own prices, staff, looks, package quantities and trial fees. Migration 019 adds ten fictional Omerga studios under the omerga-demo context. Maps identify areas only. The illustration assets are bundled and device media URIs stay local.
