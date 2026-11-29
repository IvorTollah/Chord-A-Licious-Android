# Google Play build

Flavours: `play` (Google Play Billing, billing-ktx 8.0.0) and `foss` (website/Stripe checkout, no Google libraries; used for F-Droid and GitHub).

Build the bundle:  `./gradlew :app:bundlePlayRelease`  → app/build/outputs/bundle/playRelease/app-play-release.aab (unsigned).
Sign it with your upload key (once created):
`jarsigner -keystore upload.jks app-play-release.aab <alias>`  (Play App Signing then re-signs for users).

Play Console products (Monetize → Subscriptions): `pro_monthly` and `pro_annual`, each with one base plan, auto-renewing, NZ$2 / NZ$20.
Server: CHORDALICIOUS_PLAY_SA, CHORDALICIOUS_PLAY_RTDN_SECRET (see playbilling.py). F-Droid recipe builds `gradle: - foss`.
