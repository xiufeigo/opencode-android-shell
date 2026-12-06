# Rune host bootstrap

`rune-bootstrap.js` runs at document start on the loopback UI origin. It listens for `runepresent`, `runestage`, `error`, and `unhandledrejection`. Each event becomes one JSON object sent through `LegacyBridgeChannel.invoke` with that document's capability token.

The object has one of three shapes.

- `present` carries `atMs`.
- `stage` carries `name` and `atMs`. `name` is a short identifier.
- `error` carries `name` and `message`. `message` is at most 200 characters and has no control characters.

Any other JSON is dropped. The script does not put a host object on `window`.

## Back

Android Back calls `WebView.goBack()` when `canGoBack()` is true. At the history root it yields to Android and the Activity finishes. The host does not call into the page.

## Screen

`FLAG_KEEP_SCREEN_ON` is set only while the Activity is in the foreground and the screen is on. A model round does not keep the screen on. Backgrounding the Activity clears the flag and dispatches `pagehide`. Returning dispatches `pageshow`.

## Removed

The host no longer posts notifications, requests `POST_NOTIFICATIONS`, or tracks a round to keep the screen on. File chooser, camera, the loopback static server, and startup recovery stay.

## Not checked here

The phone and tablet lanes need an emulator with KVM. This environment does not have one, so those lanes are not evidence.
