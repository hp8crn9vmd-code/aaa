# Binary export handoff

Neither SDK implementation is read, patched, or imported into AAA.
Use the original maintainer build/export paths only.

## CarLinkPro
The existing SDK verification workflow includes a step named
"Save verified staging files on manual runs". On run 49213505908
(commit 2623aa55ba57ac60ac5e29a8b540ffaa4b95149c) the staging step succeeded
and the export step was skipped because this was a pull-request run.
Open https://github.com/hp8crn9vmd-code/carlinkpro/actions and manually run
SDK verification on main. Inspect the resulting artifact listing for
carlinkpro.aar and the associated checksums/notice. No new SDK workflow is
required if this existing export supplies the approved pinned artifact.

## CarLifePro
The published release sdk-additions-34744ac provides the adapter-only AAR
and SHA256SUMS. It does not provide the full runtime JAR. Obtain a compiled
runtime with explicit credential-use and distribution authorization from its
maintainer; keep it in an approved private environment. Do not publish the
unresolved engine as a public Actions artifact or release. Obtain its
documented authorization provider separately. AAA does not change the
existing fail-closed approval boundary.

Compare authorized binary inputs with the hashes in android/app/build.gradle.kts.
If a valid newer artifact differs, review API compatibility and independently
approve a new pin; do not disable the hash check. No source inspection of the
SDKs is required for this handoff. Do not upload credentials or signing keys.
