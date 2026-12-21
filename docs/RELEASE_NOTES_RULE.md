# Riseup release notes rule

- Every prompt that changes behavior must add a new top entry to `app/src/main/assets/version_history.json` and `CHANGELOG.md` in the same change.
- `versionName` and `versionCode` must match the new entry.
- Every bullet states what the user can now do or what changed in plain English, with the tag (`[verified]`, `[partial]`, or `[not found]`).
- Never edit an old entry except to fix a wrong statement; when fixing, add the text `Corrected in {versionName}` to that bullet.
