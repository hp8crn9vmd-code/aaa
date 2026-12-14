# AAA — SDK input and build status

Both import stages succeeded. As of commit 831a7ae9d634eb1595d5d0f769edcf88d7848964, the Git tree comparison
confirmed 563 exact original file blobs and modes, 41 retired paths absent,
and 73 exact integration blobs and modes (including 49 mixed files).
This comparison is source integrity evidence, not an APK build.

## Build requirements

Use only maintainer-supplied compiled artifacts, with appropriate authorization
and public API documentation. Do not fetch or read SDK implementation source.
The inherited Gradle input hashes are pinned in android/app/build.gradle.kts
and checked by migration/build_local.py. The required filenames are
carlinkpro.aar, carlifepro-adapter.aar and carlifepro.jar.
A different authorized SDK version requires separate compatibility and hash review.

Use Python 3.11+, Git, Bash, JDK 17 and licensed Android API 37 / build tools 36.0.0.
Keep input and output directories outside this repository.
With the three approved inputs, run:

    python3 migration/build_local.py /private/sdk-inputs /private/aaa-output

The command uses a temporary clean checkout, verifies the SDK hashes, runs
assembleDebug, unit tests and lint, verifies the APK signature and writes a local
APK and checksum. It does not publish artifacts. The default build excludes
the restricted CarLife runtime and keeps authorization fail-closed. It is not
the requested full-protocol release. No SDK is downloaded or built by this script.

## Full-protocol release blockers

- Approved compiled CarLife runtime and CarLink SDK artifacts are not available
  in this checkout. The published CarLife adapter alone is insufficient.
- A legitimate CarLife authorization provider and supported peer pairing need
  to be supplied; the existing BenchAccess explicitly denies CarLife.
- Independent AAA package identity and branding, signing, application and
  receiver tests, dependency/licensing review and distribution approval remain.
- The initial manifest covers 653 selected upstream files, not the entire
  upstream repository. Documentation, examples and separate companion tooling
  outside this inventory need separate scope review.

No previous LAB test pass count is claimed for AAA. The public CI workflow
performs only source integrity checks; it never uploads or includes SDK binaries.
