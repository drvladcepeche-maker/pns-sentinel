# On-device game screen OCR

## Scope

This change extends the existing `capture_ui` Worker step. It preserves the existing Accessibility-tree snapshot and adds OCR metadata from a live screenshot.

## Runtime requirements

- Android 11 / API 30 or newer for `AccessibilityService.takeScreenshot()`.
- Accessibility service metadata must declare `android:canTakeScreenshot="true"`.
- Google ML Kit Text Recognition v2 Latin model is bundled in the APK (`com.google.mlkit:text-recognition:16.0.1`).
- No camera permission or MediaProjection prompt is required for this AccessibilityService screenshot API.

On Android 10 / API 29 and lower, `capture_ui` continues to return Accessibility labels and marks screenshot OCR as `unsupported`.

## Data flow

1. Confirm that the active Accessibility window belongs to the selected Puzzles & Survival package.
2. Collect visible, non-editable Accessibility labels.
3. Confirm the game window is present in the interactive-window list and is active/focused.
4. Fail closed if any other visible accessibility window intersects the game window. The sole exception is a strictly identified Android navigation bar: `TYPE_SYSTEM`, system window type, either package `com.android.systemui` or a null accessibility root (as Android may expose for system bars), exact title `NavigationBar0`, full display width, anchored to the physical bottom edge, and no taller than 10% of display height. Status bar, notification shade, heads-up notifications, control center, keyboards, accessibility overlays, other apps, unknown titles and unknown geometries remain blocking.
5. On API 30+, capture the default display using `takeScreenshot`.
6. Validate the game-window bounds against the captured bitmap; reject empty, inverted, negative, or out-of-image bounds without clamping.
7. Crop the in-memory bitmap to the game-window rectangle before ML Kit receives it.
8. Run ML Kit Text Recognition locally on the cropped bitmap only.
9. Return recognized text from the cropped image while translating line bounding boxes back into the existing display-normalized 0–10000 coordinate space. The response records both display dimensions and OCR crop dimensions.
10. Recycle both full-display and cropped bitmaps. No screenshot image is written to local storage.

The screenshot bitmap is not sent to Supabase. The OCR text and line coordinates are included in the existing `capture_ui` result payload and therefore are sent to the configured Worker API when the job is completed. Keep this in mind when testing screens containing player names or chat text.

## Result shape

Existing fields remain:

- `package_name`
- `captured_at_ms`
- `node_count`
- `labels`
- `note`

New field:

```json
{
  "screenshot_ocr": {
    "status": "ok",
    "engine": "google_ml_kit_text_recognition_v2",
    "processed_on_device": true,
    "image_width": 1080,
    "image_height": 2400,
    "ocr_crop_width": 1080,
    "ocr_crop_height": 2200,
    "coordinate_space": "display_normalized_0_10000",
    "text": "recognized screen text",
    "lines": [
      {
        "text": "Claim",
        "bounds": {
          "left": 4200,
          "top": 8500,
          "right": 6100,
          "bottom": 8900
        },
        "confidence": 0.98
      }
    ]
  }
}
```

Possible non-success statuses:

- `unsupported`: Android API below 30.
- `failed`: screenshot capture, conversion, or OCR failed. The `error` field contains a short diagnostic.

## Safety boundaries

This change does not add screen classification, automatic tapping by OCR, or gameplay scenario execution based on OCR output. It only adds observation data to `capture_ui`. Existing job steps and server validation are unchanged.

No screenshot is persisted as a file. OCR output is returned through the existing job completion response.

## Device validation checklist

- [ ] Install the new APK on Android 11+.
- [ ] Enable the Paurvivals Accessibility service.
- [ ] Launch Puzzles & Survival and keep it in the foreground.
- [ ] Run one `capture_ui` job.
- [ ] Confirm `screenshot_ocr.status = ok`.
- [ ] Confirm OCR text contains visible screen labels.
- [ ] Confirm line bounds are within 0–10000.
- [ ] Open another app and confirm game-window guard prevents capture.
- [ ] Test a Unity screen with no Accessibility labels and verify OCR still returns text.
- [ ] Test API 26–29 if supported; confirm OCR reports `unsupported` while Accessibility labels remain available.

## Known limitations

- OCR confidence is a recognition score, not proof that a label identifies a specific game control.
- Text-only OCR is not enough to identify icons, colors, ownership markers, or game state.
- No action may be taken based solely on a recognized string. A separate classifier and post-action verification layer are required.
- Device build and live gameplay validation have not yet been run in this repository workflow.


## Android system-window allowlist

The Redmi 10C reports a visible bottom navigation window while the immersive Unity game window spans the display. The guard therefore permits only the exact bottom navigation window signature observed on this device. This is not a package-wide exception for `com.android.systemui`. The pure helper is unit-tested against status-bar, notification-shade, unknown-system-window, keyboard, foreign-package, partial-width, non-bottom and oversized cases. Any unrecognized system window continues to block OCR.

The allowlist is deliberately device/layout-specific. If an OEM update changes the window title or geometry, OCR fails closed until the new window signature is independently inspected and tested.
