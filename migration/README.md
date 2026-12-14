# AAA — independent projection integration

Status: foundation import preparation, not a buildable release.

- HeadSwap Desktop pinned to v0.6.13, commit 372698938112e7d95bab4fa597d833ecdc0d05e2. The original repository is not modified.
- The foundation manifest is based on the previous DriveBridge-LAB migration inventory as a classification aid only. Imported bytes come exclusively from HeadSwap Desktop. The first stage verifies 563 retained files against SHA-256, excludes 41 retired files and defers 49 mixed or adapted files. Other upstream paths outside the selected inventory must be reviewed before claiming a complete migration.
- Mixed files (including BridgeService, AaBridge and UI wiring) must be separated at the application boundary. Keep shared media, desktop, display, audio and input functionality. Do not remove every file under aa/ merely because of its name. Do not include legacy projection wire protocols, transport, handshake or authentication implementations.
- CarLifePro and CarLinkPro are opaque binary dependencies: no reading, copying, decompiling, patching or modifying their implementation. Use only published API documentation and owner-supplied, integrity-pinned AAR/JAR artifacts. Do not modify either repository.
- CarLifePro currently publishes an adapter-only AAR at sdk-additions-34744ac; the full approved runtime is not available as a published binary. CarLinkPro has no release assets listed at inspection time. Obtain authorized compiled SDKs and their official API contracts before implementing the two independent adapters. Do not bypass authentication or bundle unresolved credentials.
- Keep native USB, Wi-Fi and authorized debug tunnel modes subject to actual SDK capabilities. No unsupported transport is to be advertised as operational.
- Build, test and sign only after the two adapters compile and pass controlled receiver tests, integrity checks, permissions, license and distribution review. No APK or release is produced by the import workflow.

Run foundation import manually with `python3 migration/import_foundation.py` from the repository checkout. It does not build or execute upstream code.
