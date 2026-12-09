# Isolates for English text inside Arabic strings

**Ticket**: #78
**Date**: 2026-12-08
**Status**: accepted (PR for #78)

## Context

- The Arabic UI holds English names (Android Auto, Start head unit server, QDLink, USB, Hopscreen), versions, hashes and text placeholders.
- The Unicode bidi algorithm orders each such run by its neighbours. In an Arabic line it moved a full stop to the front of a button name, flipped the parentheses of `v1.3.0 (9354356)`, and let a button name break over two lines (#78).
- Before this change the strings used three methods at once: plain text, no-break spaces in some names, and an RLM (U+200F) after some punctuation.
- Min SDK is 29. Android 10 and later lay out text with ICU, which supports isolates.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **FSI ... PDI around every Latin run, no-break spaces inside multi-word names** | One rule for every string; the unit cannot be reordered from outside; no mark is needed after punctuation; a plain JVM test can check it | The marks are invisible, so a translator can delete one by mistake (the test catches it) |
| RLM after each punctuation mark between English runs | No wrap marks | Fixes one symptom at a time; a new string needs a new judgment; does not stop a name breaking over two lines |
| `BidiFormatter.unicodeWrap` in code | Library call | Only works for text that code builds; not for the strings in `values-ar`; needs Android classes, so a plain unit test cannot run it |
| Rephrase the Arabic so no English ends a sentence | No marks | Changes wording; the owner asked for the same wording |

## Decision

- In every `values-ar/strings.xml`, wrap each Latin run in U+2068 (FSI) and U+2069 (PDI), written as `&#8296;` and `&#8297;`. A Latin run is an English name, a version or hash, or a text placeholder (`%1$s`). Digits alone are not a run.
- Inside a multi-word name, use U+00A0 (`&#160;`) for every space, so the name never breaks.
- Keep a placeholder and the name before it in one unit when they read as one thing (`Hopscreen %1$s`).
- Use no RLM in Arabic strings. A full stop or comma after a PDI, between Arabic and the end of the line, takes the direction of the line, so the RLM is no longer needed. The old RLM in `car_lead`, `about_build`, `about_build_label` and `dev_tls_started` is removed.
- For text that code builds, use `BidiText.isolate` (a pure function). The Home footer is `BidiText.byline`: the author string, ` · `, and `v<version> (<sha>)` as one isolate.
- Do not change the English strings. In LTR text an isolate has no visible effect, so the English side needs no change.
- Text that code puts into a placeholder that the string already isolates goes in plain, with no marks of its own. The update code used `BidiFormatter.unicodeWrap` there, which put an embedding and an RLM inside the isolate. #112 removed it.
- `ArabicStringsBidiTest` enforces the rule: it fails for a Latin run that is not isolated, for a plain space inside a run, for a known multi-word name with a plain space, for two isolates joined only by spaces (one name split in two), for unpaired or nested isolates, and for any RLM. A Latin run includes accented and full-width Latin letters. It reads the Arabic file of `main` and of the `github` flavor.

## Consequences

- A new Arabic string with an English word fails the unit tests until it is wrapped. The failure names the string and the run.
- Wording is unchanged. Only bidi marks and the spaces inside English names changed.
- A name that comes from the car or the user (`%1$s`) is isolated too, so an English car name no longer moves the punctuation next to it.
- The unit test checks the marks, not the pixels. Layout on a real screen is a phone check.

## Artifacts

- Issue #78
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/ui/BidiText.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/ui/ArabicStringsBidiTest.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/ui/BidiTextTest.kt`
- Issue #112: `app/src/github/kotlin/io/github/mohammedelsayedahmed/hopscreen/update/UpdateText.kt`, `app/src/testGithub/kotlin/io/github/mohammedelsayedahmed/hopscreen/update/UpdateTextBidiTest.kt`
