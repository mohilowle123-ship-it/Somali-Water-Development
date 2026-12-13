# SOM WATER APP version gate (staged rollout)

## Scope
- Android minimum supported version: 1.9.4 / VersionCode 14.
- Web clients remain supported.
- User JWTs are forwarded to Supabase; database RLS remains the authorization boundary.
- The gateway uses the project's public legacy anon key from the Edge Function runtime. It does not use the service-role key.
- Only Auth, REST, Storage and the existing `clever-processor` Edge Function routes are proxied. Realtime WebSocket remains on the Supabase Realtime endpoint.

## Required staged rollout
1. Build and test Android 1.9.4 and the updated web client.
2. Deploy `swd-version-gateway` with JWT verification disabled at the Edge Function platform layer because password sign-in has no user JWT yet. The function itself forwards user Authorization unchanged; Auth validates credentials and REST RLS validates user access.
3. Publish the updated web client and distribute Android 1.9.4. Existing Android versions below 14 will receive HTTP 426 from the gateway when their WebView loads the updated web client.
4. Verify real logins, refresh, collectors' RLS boundaries, Admin visibility, customer/payment reads and writes, appointments, cancellation and Realtime.
5. Only after all supported web traffic is on the gateway and 1.9.4 is available, separately approve disabling the old publishable key. That final cutover is what closes the direct-Supabase bypass used by older native APKs. Do not disable the old key before this point.
6. Compare production row counts and representative record checks before/after. No schema or data migration is part of this change.

## Rollback
- Before old-key retirement, rollback is to restore the previous web HTML and Android build; direct API access remains available.
- After old-key retirement, re-enable the previous public key immediately if the gateway has an outage, then restore the prior web/app route. Do not change RLS or customer/payment data as a rollback mechanism.

## Security note
The version headers enforce compatibility for unmodified official clients, not tamper-proof device identity. A modified client can spoof headers. Strong anti-tamper enforcement requires a later Play Integrity validation rollout.
