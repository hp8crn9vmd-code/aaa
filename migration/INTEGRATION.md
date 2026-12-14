# Application integration stage

The initial 563 unchanged foundation files were imported from HeadSwap Desktop.
The application-side boundary implementation is reused from the existing
DriveBridge-LAB application at 0c0fef342f217ca1da19a14ad62a28f821891c1f, not from either SDK implementation.
This restores 49 previously deferred mixed files plus application-side adapter,
support and notice files. This is an explicit reuse decision to avoid
reimplementing already separated host integration. The original non-protocol
files remain hash-verified; the mixed files require a change-scope review.

The import never fetches CarLifePro or CarLinkPro, copies their binaries, reads
their source, or changes their repositories. Only app-side files and notices
are selected by an explicit pinned Git blob inventory. Previous test results
are not copied or claimed for AAA. No engine authorization gate is removed.

The imported Gradle configuration still expects the exact three pinned
SDK artifacts in android/app/libs. Obtain them from their maintainers as
authorized, compiled artifacts with public API contracts. The adapter-only
CarLifePro release is not the full runtime, and no published CarLinkPro AAR
was observed. Do not use a legacy embedded credential or bypass peer approval.
The inherited package identity and app branding require an AAA-specific review.
Only build and publish after dependency, license, credential, signing and
actual integration validation. This workflow imports code, not an APK.
