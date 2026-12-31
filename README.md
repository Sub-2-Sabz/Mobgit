# Mobgit

A git client for Android (Kotlin, Jetpack Compose, Material 3) that runs real `git`.

## Build on GitHub
1. Put every file of this project in the repository, including the hidden `.github` folder.
2. In **Settings → Secrets and variables → Actions**, add `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`.
3. Open **Actions → Build → Run workflow** (a push to `main` also starts it).
4. Download the APK from **Releases** and install it.

Without the two secrets the workflow only makes a debug APK, and in-app updates won't work.
Keep the key safe: an update signed with a different key cannot be installed.

## Updates
Each successful build on `main` publishes release `v1.0.<run number>`. The app finds it,
downloads it and installs it. Android asks you to confirm at least the first time.
The repository must stay public for the updater to reach it.

## Accounts
Add one account per identity, with an access token (https), an Ed25519 SSH key, or both.
The host of the repository address selects the account; if several match, Mobgit asks,
then remembers your answer for that repository.

Browser sign-in (GitHub, GitLab) needs your own OAuth app with device flow enabled;
paste its client ID in Settings.

## Layout
| Path | What it holds |
|---|---|
| `core/git` | Git runner, operations, parsers |
| `core/accounts` | Accounts, encrypted secrets, URL matching, SSH keys, provider APIs |
| `core/update` | In-app updater |
| `ui/components` | Reusable rows, dialogs, pages and the animated mark |
| `ui/screens` | Screens |
| `scripts/build-native.sh` | Cross-compiles git, curl, Mbed TLS and OpenSSH |

Versions of the native tools are in `scripts/versions.env`.

## Limits
- 64-bit ARM phones only (`arm64-v8a`).
- SSH keys are Ed25519 only.
- No GPG signing (SSH signing works), Git LFS, or git's Perl/Tk tools (`send-email`, `add -p`, `gitk`).
- Repositories are normal folders (`Mobgit` in internal storage by default), so Mobgit needs
  *All files access*. Other apps with that access can change them, including their git settings.
- Shared storage has no symlinks or executable bits.
- Git hooks don't run.
- Native source downloads use HTTPS but are not checksum-pinned.
