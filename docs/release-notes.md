# Release notes

## Unreleased

### Desktop and phone

- New desktop layout, icon player bar, expanded disc view and mini player with pin.
- Wrapped on desktop, one page per story, combining PC and phone listening.
- A paired PC can view and edit the phone's playlists.
- A paired PC reconnects without a code and can control the phone's player. **Forget computers**
  in the phone's pairing dialog revokes this.
- Fixed: slider click position, display scaling, and a window that stopped redrawing on Hyprland.

Update both the phone and the PC app.

### Offline privacy

**Restart your phone after updating.**

- Swara no longer requests the internet permission. A library the app uses (ONNX Runtime) had added
  it, along with a startup component for Microsoft telemetry. This update removes both.
- On Android 10, an updated app can still open network connections until the phone restarts.
  In our emulator tests, restarting blocked them. See [Offline privacy](offline-privacy.md#android-10-restart-after-updating).
