# Read the QDLink car table at run time, only from the QDLink app signed for Google Play

**Ticket**: #58
**Date**: 2026-12-05
**Status**: accepted (PR #59)

## Context

- A QDLink car does not send its make and model as words. In `CAR_INFO` it sends codes: `CarFactory` (maker), `CarType` (type) and `HUFactory` (head unit). `CarName` is often empty. The first test car sends 003 / 2CC / 107 and an empty `CarName`.
- The QDLink phone app (`com.neusoft.qdrivelink`) has the file `res/raw/linkmanager.db3`. Its `linkmanager` table maps the three codes to the maker and the maker's project code. Version 1.9.8 has 170 rows. For 003 / 2CC / 107 the row says `Geely` and `SS11-A1`; SS11 is Geely's code for the 4th-generation Emgrand.
- The owner wants the name to come from the car and to show at once, with no step for the driver. The driver can confirm the name or type another one.
- On 2026-12-05 the owner chose to read the table at run time and not to copy the file or its rows into Hopscreen.
- The owner's phone does not have the QDLink app. So Hopscreen also needs its own short list to name the test car.
- Any app can use the package name `com.neusoft.qdrivelink` on a phone that does not have the real QDLink app. So the package name alone does not show that the file is QDLink's.

## Options Considered

Where the name comes from:

| Option | For | Against |
|--------|-----|---------|
| Ship a copy of the table in the APK | Works without the QDLink app | Copies another vendor's data; the owner refused it |
| Hopscreen's own list only | No link to another app | Names only the cars that we checked |
| **Read the table from the installed QDLink app; Hopscreen's own list when it is not there** | Uses the full, current table when the QDLink app is on the phone; nothing is copied into Hopscreen | Depends on QDLink's package name, file path and table columns; needs a `<queries>` entry |
| The driver types the name | Simple | The owner refused it: the name must come from the car |

Which QDLink app to trust:

| Option | For | Against |
|--------|-----|---------|
| Any app with the package name | Works with QDLink copies from every store | Another app can give Hopscreen a false table and false text |
| **Only the app signed with the Google Play certificate of QDLink** | Only the real QDLink build is read | A QDLink build signed with another key, or a new signing key, is not read |
| A list of several certificates | Covers other known builds | No other QDLink signing key is known now |

## Decision

- Read the table at run time. Open the QDLink APK read-only, copy `res/raw/linkmanager.db3` to Hopscreen's cache (at most 2 MB; the file is about 55 KB), open the copy read-only, and run one query by maker and type code.
- Read only when the package has the signing certificate with SHA-256 `dfc766cad2d7f5a67ebef4d8834a77a098ae8cb31ae13bcd3e52203e61212fe2` (`PackageManager.hasSigningCertificate`). This value is read from QDLink 1.9.8, whose APK has the Google Play source stamp. For any other certificate, log "QDLink app signature not recognized" and use Hopscreen's own list.
- Do not use a row that has long text or control characters. Read an empty (NULL) column as empty text.
- Keep Hopscreen's own list (`KnownCars` in `CarNames.kt`): maker codes, and the models that we checked in a real car or from a public source. We write this list; it is not a copy of the QDLink table.
- Never put the QDLink file or its rows in the repository or in the APK. Tests use made-up rows in the same columns.

## Consequences

- If QDLink changes its file path, table or columns, the read fails. The app logs "QDLink table not readable", uses its own list, and the link continues.
- If QDLink gets a new signing key, the app uses its own list until we add the new value. The log line shows the cause.
- A QDLink build from another store with another signing key is not read.
- The manifest has a `<queries>` entry for `com.neusoft.qdrivelink`, so the app can see that package.
- The cache holds one copy of the table for each QDLink version. A new version replaces the old copy.
- With no QDLink app, a car that is not in Hopscreen's list shows its make only, or "your car" when the maker code is not known.

## Artifacts

- Issue #58, PR #59
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/car/QdlinkCarTable.kt`, `CarNames.kt`, `CarIdentityFinder.kt`
- `app/src/main/AndroidManifest.xml` (`<queries>`)
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/car/CarNamesTest.kt`
