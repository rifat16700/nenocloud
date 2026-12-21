# Upstream TeleDrive v1.8.0/v1.8.1 port - remaining work

Branch: `feat/collection-redesign` (created from `main` after PR #8 was merged).

## Done (merged in PR #8, main `31ee3ba`)

- Resume playback (Room 19 -> 20, playback_positions), Playback settings switch
- App lock (biometric/device credential, auto-lock), Block screenshots, Encrypt thumbnails,
  Encrypt uploads (encryptFiles + key backup), Restore encryption key - new Security settings section
- Per-drive channel columns on `storage_channels` (Room 20 -> 21, re-stamped in 21 -> 22)
- Copy image to clipboard in the preview
- Transfer speed in the progress notification
- 17 UI translations
- Gallery: Favorites album card, Archived view, album sorting (also in the Albums tab),
  long-press album menu on touch (rename/storage/organize/info/trash)
- In-folder search (folder chip), file details path
- G-photos: full image details in the info card, real in-window glass, caption/date/location
  editing (RPCs AQNOFd, DaSgWe, EtUHOe), image disk cache (192 MB, cleared from Settings > Storage),
  thumbnail quality setting (Low/Medium/High)
- Settings: circular icons on rows, Account header with avatar/handle/status

## Next: collection redesign (feat/collection-redesign)

`CollectionScreen` + `CollectionViewModel` serve Archived, Favorites, Hidden, Available offline and Trash.

1. Add a single toggle in the top bar actions:
   - list mode icon = media (image) icon; media mode icon = file icon
   - default: list mode (files + folders + media rows)
2. Media mode:
   - hide folders, show only IMAGE and VIDEO files
   - grid layout like the gallery
   - tab bar All / Photos / Videos / Albums (Albums only for collections that can hold folders)
   - reuse the gallery tab strings and grid components
3. Apply to every collection type; keep selection, sort and download-missing working in both modes.
4. Persist the chosen mode per collection (SharedPreferences or SavedStateHandle).

## Remaining upstream items after that

- Per-drive key store: use `ownKey`/`sharedKey`/`encryptUploads` columns; keep the global key as fallback
- Hidden: separate file/media sections; Archived: gallery view with tabs
- Folder icon/color presets, full file actions in search (#160)
- Encrypted/split video thumbnails (#146), FileProvider scoping
- Remaining security hardening (thumbnail sealing, sealed proxy credentials, KDF)
- Home empty state

## Done on `feat/collection-redesign` (PR #9)

- Natural name sorting: `nameKey` on files and folders (Room 22 -> 23, indexed and
  backfilled in the migration); SQL and in-memory sorts use it
- Apps/Books storage categories (Room 23 -> 24, data-only reclassification)
- See-all action on the Home favorites section
- Settings icons for every switch/click/slider row in the main sections, Appearance and About
- Download SHA-256 verification was already implemented in `TransferExecutor`
  (`finalizeDownload` hashes while writing); nothing to port

## Notes

- Only Android matters; desktop items are skipped.
- Do not modify upload mechanisms; call them only.
- Room is at version 25; add new migrations with matching `@ColumnInfo(defaultValue = ...)`
  on entities, and never change an entity's defaults after a version ships (identity hash).
