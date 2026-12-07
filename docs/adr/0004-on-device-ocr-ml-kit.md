# 0004. On-device OCR with Google ML Kit; no cloud OCR

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

Receipts must be read without sending images off the phone.

## Options considered

1. ML Kit text recognition and document scanner.
2. PaddleOCR on ONNX Runtime.
3. Tesseract.
4. Cloud OCR or an AI vision model.

## Decision

Option 1, with our own parser for total, date, shop and payment method. Option 2 is the fallback if spike 1B misses its accuracy gate. Cloud OCR is out.

## Consequences

Free, offline and small. Accuracy depends on our parser, measured on a fixed set of real Italian receipts in CI. The document scanner is Android only; iOS would use Apple's VisionKit.
