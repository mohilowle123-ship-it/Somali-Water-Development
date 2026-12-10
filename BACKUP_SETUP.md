# SOM WATER APP — Backup setup and recovery checklist

This workflow creates an encrypted logical backup of the application database. Changes in this branch are limited to backup verification and documentation; they do not modify application source, database schema, RLS policies, or production records.

## Required repository Actions secrets

Add these in GitHub → Settings → Secrets and variables → Actions → New repository secret:

1. `SUPABASE_DB_URL`: the Supabase Session pooler connection string from the project's Connect panel. Never put this value in source code or chat.
2. `BACKUP_PASSPHRASE`: a long, unique encryption passphrase. Store it safely in a password manager. Without it, encrypted backups cannot be opened.
3. `SUPABASE_TEST_DB_URL`: the Session Pooler connection string for the separate test project `fxeayuthqtehypswwtzo` (port `5432`). Never use the production connection string for this secret, and never put the value in source code or chat.

## What the workflow does

- Runs manually, daily at 02:15 UTC, and when this workflow file is pushed to main.
- Exports database roles, schema and application data with Supabase CLI.
- Encrypts the archive with GPG AES-256 before uploading it as a GitHub Actions artifact.
- Verifies the SHA-256 checksum, decrypts the archive in the runner, and checks that the archive can be read before uploading.
- Keeps each encrypted artifact for 30 days.

A successful backup workflow run confirms the export, encryption, checksum, and in-run decryption/archive-read checks. It does not by itself prove that a restore into another database works.

## Isolated restore verification

The manual workflow `.github/workflows/supabase-restore-test.yml` uses the encrypted backup artifact from a selected successful backup run (default run ID `48513311288`). It is restricted to the separate test project `fxeayuthqtehypswwtzo`: before any restore, it validates the Session Pooler URI's project reference, port, host and database name, and rejects the production project reference. It also creates and uploads an encrypted pre-restore snapshot of the test database, then refuses to continue if application tables/views already exist. The restore runs in one transaction and stops on SQL errors. A post-restore check requires application tables and rows. The workflow never selects production as a restore target.

To run it after the workflow is merged, open GitHub Actions → **Isolated Supabase Restore Test** → **Run workflow**, keep the default backup run ID unless selecting another verified backup, and start the run. The encrypted pre-restore test snapshot is uploaded as a separate 30-day artifact. If the target is not empty, the workflow stops without modifying its existing application data. Do not bypass the target checks or point this workflow at production.

## Important coverage limits

Supabase CLI database dumps exclude Supabase-managed schemas such as `auth` and `storage`. The workflow therefore backs up the application database schema/data and roles, but is NOT a complete Auth/Storage backup. Storage object files are not contained in a database dump. Do not treat this workflow as a replacement for a complete disaster-recovery plan.

## Recovery checklist — complete and record each item

- [ ] **Scheduled-run verification:** after this workflow is merged, confirm at least one run triggered by the daily schedule completes successfully. The schedule is 02:15 UTC (05:15 Somalia time).
- [ ] **Separate restore test:** create/use a separate non-production Supabase test project. Restore a downloaded encrypted artifact there only after checking its checksum and decrypting it. Compare expected tables and row counts. Never restore over production as a test.
- [ ] **Auth recovery plan:** document and test a separate safe method for required Auth users/settings. The current logical dump does not back up the managed `auth` schema.
- [ ] **Storage recovery plan:** separately protect Storage object files and document bucket/policy/settings recovery. A database dump alone does not preserve uploaded object contents.
- [ ] **Off-site copy:** choose a separate private storage location, then copy encrypted artifact and checksum there. Do not store the passphrase beside the encrypted backup. Keep access restricted and periodically verify the copy.
- [ ] **Restore runbook:** document the restore sequence, required credentials, project settings/extensions, and post-restore checks before any real recovery.

These checklist items remain pending until their individual tests are completed and recorded. Do not run a restore against the production project as part of verification.

## Retention and security

Artifacts are encrypted, but repository users who can access Actions artifacts can still download the ciphertext. Keep the passphrase private and rotate it if exposed. GitHub artifact retention is 30 days; download encrypted artifacts to a separate secure location for longer retention.

## Restore safety

A restore can overwrite newer data. First decrypt and restore into a separate test project, verify schema and row counts, then plan any production recovery separately. Do not use DROP, TRUNCATE, broad DELETE, or production RESET for backup verification.
