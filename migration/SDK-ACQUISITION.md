# SDK binary acquisition record — 2026-12-14

The following independently exported binaries were obtained from their successful
second-attempt GitHub Actions runs. Their bytes were hashed outside the repository
without inspecting library implementation or opening their AAR contents.

| File | Bytes | Observed SHA-256 | Result |
| --- | ---: | --- | --- |
| carlinkpro.aar | 445713 | a7506d4a9e2ac29796eee73f765de22d502dce8ca3291b86be9828095b119a88 | Matches AAA Gradle pin |
| carlifepro-adapter.aar | 73651 | 6862908434307c61fb0a98b62d49a4b43802fd6bcd1f964666e3cea95b6554c5 | Matches AAA Gradle pin |

- CarLinkPro run: https://github.com/hp8crn9vmd-code/carlinkpro/actions/runs/49284765617
- CarLinkPro artifact: https://github.com/hp8crn9vmd-code/carlinkpro/actions/runs/49284765617/artifacts/16753580159
- CarLifePro run: https://github.com/hp8crn9vmd-code/carlifepro/actions/runs/49284945312
- CarLifePro artifact: https://github.com/hp8crn9vmd-code/carlifepro/actions/runs/49284945312/artifacts/16751594243

The CarLife export archive contains the adapter AAR, documentation and reports,
but no complete engine JAR. Its reports/EXPORT.md confirms the engine must be
supplied separately. The engine and authorized provider remain release blockers.
Do not substitute the adapter for the engine or bypass authorization.
No SDK binary or source was committed to AAA. No APK was built, signed,
tested on a device or published by this acquisition step.

The AAA source audit passed in run
https://github.com/hp8crn9vmd-code/aaa/actions/runs/49284598606.
This is not an application build result.
