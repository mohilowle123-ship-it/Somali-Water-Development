# SOM WATER APP version gate (staged rollout)

## Scope
- Android minimum supported version: 1.9.3 / VersionCode 13.
- Web clients remain supported.
- User JWTs are forwarded to Supabase; database RLS remains the authorization boundary.
- The gateway reads the modern publishable key from `APP_PUBLISHABLE_KEYS` in the Edge Function runtime. It does not use the legacy anon key or a service-role/secret key.
- Auth, REST, Storage and the existing `clever-processor` Edge Function routes are proxied. Realtime WebSocket remains on the Supabase Realtime endpoint and must be protected by retiring the previous publishable key only after the replacement-key cutover is approved and verified.

## Required staged rollout
1. Build and test Android 1.9.4 and the updated web client.
2. Deploy `swd-version-gateway` with JWT verification disabled at the Edge Function platform layer because password sign-in has no user JWT yet. The function itself forwards user Authorization unchanged; Auth validates credentials and REST RLS validates user access.
3. Publish the updated web client and distribute Android 1.9.4. Existing Android versions below 13 will receive HTTP 426 from the gateway when their WebView loads the updated web client.
4. Verify real logins, refresh, collectors' RLS boundaries, Admin visibility, customer/payment reads and writes, appointments, cancellation and Realtime.
5. The current production clients already contain the active `sb_publishable` key. Therefore disabling only the legacy `anon` key will NOT block older APKs. To enforce the version gate against existing APKs, first create a second publishable key in Supabase (dedicated to the gateway rollout), update the new web/Android clients to use it and set `APP_PUBLISHABLE_KEYS` to the same key, deploy and verify all new clients, then obtain explicit approval before deactivating the old publishable key. This key retirement is what blocks direct Storage and Realtime access from old APKs. Do not deactivate either key until the replacement key is confirmed active and all web/Android flows pass.
6. Compare production row counts and representative record checks before/after. No schema or data migration is part of this change.

## Rollback
- Before old-key retirement, rollback is to restore the previous web HTML and Android build; direct API access remains available.
- After old-key retirement, re-enable the previous publishable key immediately if the gateway has an outage, then restore the prior web/app route. Do not change RLS or customer/payment data as a rollback mechanism.

## Security note
The version headers enforce compatibility for unmodified official clients, not tamper-proof device identity. A modified client can spoof headers. Strong anti-tamper enforcement requires a later Play Integrity validation rollout. This rollout is not production-complete until the publishable-key replacement and retirement sequence above is completed and tested.
