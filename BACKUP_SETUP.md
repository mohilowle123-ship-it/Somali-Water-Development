# SOM WATER APP — Backup setup

This branch adds an encrypted GitHub Actions backup workflow. It does not run against production until this branch is reviewed and merged into `main`.

## Required repository Actions secrets

Add these in GitHub → Settings → Secrets and variables → Actions → New repository secret:

1. `SUPABASE_DB_URL`: the Supabase database connection string from the project's **Connect** panel. Prefer the Session pooler connection string if the runner cannot connect over IPv6. Never put this value in source code or chat.
2. `BACKUP_PASSPHRASE`: a long, unique encryption passphrase. Store it safely in a password manager. Without it, encrypted backups cannot be opened.

## What this workflow does

- Runs manually, daily at 02:15 UTC, and when this workflow file is pushed to main.
- Exports database roles, schema and data with Supabase CLI.
- Encrypts the archive with GPG AES-256 before uploading it as a GitHub Actions artifact.
- Keeps each encrypted artifact for 30 days and writes SHA-256 checksums into the archive and alongside it.
- Fails if either required secret is missing or an export is empty.

## Important coverage limits

Supabase CLI database dumps exclude Supabase-managed schemas such as `auth` and `storage`. This workflow therefore backs up the application database schema/data and roles, but is NOT a complete replacement for Supabase's managed daily backups or a full Auth/Storage backup. Verify native Supabase backups in Dashboard → Database → Backups, especially before any destructive update.

Artifacts are encrypted, but repository users who can access Actions artifacts can still download the ciphertext. Keep the passphrase private and rotate it if exposed. Artifact retention is 30 days; periodically download encrypted artifacts to a separate secure location for longer retention.

## Restore safety

Never restore over production as a test. First decrypt and restore into a separate test project, verify schema and row counts, then plan any production recovery separately. A database restore can overwrite newer data.

## Before enabling

Review this branch, merge it into main, add both secrets, then run **Actions → Encrypted Supabase Backup → Run workflow** once. Confirm the run succeeds and download the artifact to verify that it can be decrypted with the stored passphrase.
