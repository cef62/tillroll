# 0190. Attachments open inside the app, from memory

- Status: proposed
- Date: 2026-12-27
- Step: v0.2.x, owner feedback on v0.2.0

## Context

The screens list an attachment's type and size only, and nothing opens it, so the owner cannot see which receipt is
attached. Attachments are photos and PDFs of up to 20 MB, encrypted on disk (ADR 0040), and the app lock (ADR 0110)
must cover them like every other screen. The code freezes three days after this change.

## Options considered

1. Open the file in another app through the `FileProvider`. Little code, but it needs a decrypted copy on disk for as
   long as the other app may read it, the other app can keep it, and it stays visible after Tillroll locks.
2. An in-app viewer: photos decoded from memory, PDFs drawn by the platform's `PdfRenderer`.
3. An in-app viewer from a library (Coil, Telephoto, a PDF viewer). Several new dependencies for two screens.

## Decision

Option 2, with no new dependency.

- `AttachmentItem` (`:shared` `ui/components`) shows a 56 dp thumbnail and the file's name; a tap opens a full-screen
  viewer: one page at a time; pinch, double tap or a TalkBack action to zoom; Previous and Next for a PDF. The
  expense detail and the expense form use it, the form also for files picked but not saved yet.
- `PreviewRenderer` is the platform part; `:androidApp`'s `AttachmentRenderer` implements it. Photos go through
  `decodeUpright`, the decoder of the trip export (ADR 0170), so a preview is upright exactly when the export is.
- Bytes are decrypted per drawing and dropped after it, one file at a time, so many large files cannot fill memory.
  `PdfRenderer` reads only from a file, so the PDF is written to a cache file that is deleted **before** the first
  byte is written: only the open descriptor reaches it, and the system frees it when that closes, also when the app
  is killed.
- The viewer is a `Dialog` inside the app's composition, opened from plain `remember` state: Back closes it, the form
  below keeps its text, and the lock removes it with the screen. It does not reopen after unlocking.
- A file that cannot be drawn (damaged, missing, password-protected PDF) keeps the placeholder icon, and the viewer
  says so. It never crashes the list.

## Consequences

- No sharing or "open with" from the viewer; a receipt leaves the app through the trip export or the backup.
- A PDF is parsed again for each page turned. `ponytail:` fine for invoices; keep the renderer open if a long document
  ever feels slow.
- PDF text cannot be selected or searched.
- PDF drawing is tested on the emulator (`AttachmentRendererDeviceTest`): Robolectric has no `PdfRenderer`.
