# Scanning and price check

Barcode scanning and label reading run fully on the phone, using the bundled ML Kit models
(`com.google.mlkit:barcode-scanning`, `com.google.mlkit:text-recognition`). No Play services
and no model download, so it works offline.

- Live scan: CameraX preview plus an `ImageAnalysis` analyzer that feeds frames to the barcode scanner.
- "Try a sample label": draws a real EAN-13 barcode and a printed label in code, then runs the same
  scanner and text recognizer on that bitmap. This is how the emulator (virtual room camera) proves ML Kit.
- Price check: text recognition reads the label, a regex pulls an `Rs`, `INR` or rupee-sign amount,
  and the product name line is matched against the seeded catalogue.

Limits, stated plainly:

- The catalogue and system prices are seeded in `scan/Catalogue.kt`. A real app would sync them.
- The scan frame is a visual guide. Detection looks at the whole camera image.
- Price reading is only as good as the print and the light. If no price is found the screen says so.
- A scan is saved only when the person taps "Add to task", because evidence is append-only.
