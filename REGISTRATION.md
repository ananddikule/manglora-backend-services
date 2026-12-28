# Registration

Start Mangalora_services first. Liquibase applies 050-registration-otp once. Deploy the Android client and API together because registration now returns a challenge before login.

## Temporary developer verification

Use an isolated development database via SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD. Start the API with only dev active.

    SPRING_PROFILES_ACTIVE=dev ./gradlew bootRun

With only `dev` active, register using test details and enter `000000`. Jenkins deployments using exactly the `dev` and `kubernetes` profiles can opt in by setting `MANGLORA_OTP_TEST_MODE=true`. The Kubernetes default in the absence of that setting is real delivery. All other profile combinations use real verification regardless of this flag.

In test mode the server still requires a pending registration. It skips email confirmation and queues no notification jobs. The resulting `APP_USER` persists in that database. Anyone who can reach this test endpoint can create an account using someone else's contact details. Use isolated test accounts and restrict access. Disable test mode for real registrations. After switching between modes, register again to obtain a fresh challenge.

## API

POST under /manglora-service/api/auth with JSON.

* /register takes fullName, mobile, email and password. Confirm the password on the client. The server ignores any username supplied by old clients and generates an internal identifier. HTTP 202 returns challengeId, emailRequired, expiresIn and resendAfter in seconds.
* /register/resend takes challengeId. Allow 60 seconds between requests and two resends per registration. Only the current generation is accepted.
* /register/verify takes challengeId, otp and, when required, emailOtp. Use strings to preserve leading zeros. HTTP 200 returns the login session. Codes expire after five minutes. Five incorrect attempts exhaust the challenge.

## Real delivery

Run both services against the same PostgreSQL database and Kafka cluster. Configure MANGLORA_KAFKA_SERVERS and the same secret MANGLORA_OTP_KEY in both services. Generate it once with openssl rand -base64 32 and store it in your secrets manager. Provision manglora.registration.otp.v1 with producer and consumer permissions. Kafka carries outbox IDs. The worker loads pending deliveries and derives the code for each channel. Failed sends retry until expiry. A crash between provider acceptance and database commit can repeat a message.

On manglora_ai_notificationservice configure META_WHATSAPP_GRAPH_VERSION (vNN.N), META_WHATSAPP_PHONE_NUMBER_ID, META_WHATSAPP_TOKEN, META_WHATSAPP_OTP_TEMPLATE (authentication with copy-code button) and META_WHATSAPP_LANGUAGE (default en_US). For SMTP set MANGLORA_SMTP_HOST, MANGLORA_SMTP_PORT (default 587 with STARTTLS), MANGLORA_SMTP_USERNAME, MANGLORA_SMTP_PASSWORD and MANGLORA_SMTP_FROM.

Email verification is enabled by default. Set MANGLORA_OTP_EMAIL_ENABLED=false in the API for WhatsApp-only verification. In that mode the supplied email is unverified and must not be used for account recovery without verification.
