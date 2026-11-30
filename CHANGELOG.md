# Changelog
## [0.1.0] - 2026-11-11

### Added
- Initial development version of the AHB-Lite master BFM project.
- Shared `AhbMasterBfmResponder` test fixture, replacing the separate SINGLE and burst harnesses.
- Transaction-level reference model (`AhbMasterBfmReferenceModel`) and in-order scoreboard (`AhbMasterBfmScoreboard`).
- `AhbMasterBfmChecker`, which runs driver operations through the model and scoreboard.
- Passive bus monitor (`AhbMasterBfmMonitor`). The checker compares bus beats with the model and the driver's responses with the bus.
- Reference-model, scoreboard, checker, and monitor test suites, including seeded random traffic; the BFM regression now runs 131 tests in nine suites.

### Changed
- Begin adapting the chiselWare DFF template into the AHB-Lite master BFM.
- Rename the module directory to `modules/ahbmasterbfm` and move Scala sources into the `o02/t002/ahbmasterbfm` directory structure.
- Update the Makefile and sbt configuration for organization `02`, team `002`, and core `AhbMasterBfm`.
- Update the README with the BFM project description, team, development setup, and implementation status.

### Notes
- The BFM's initial development version is `0.1.0`.
- Earlier entries below describe the inherited DFF template.
- BFM implementation and verification are still in progress.

## [0.8.5] - 2026-10-07
### Added
- build.sbt to allow images in Scaladoc pages
### Fixed
- Use variables for params in cov and ipf targets in Makefile
- Update UG to use factory method as required
- Fixed formatting on LICENSE.MD
### Changed
- Simplified fromMap code to remove trap for bad values; checking should be pushed to IPF code
- Changed license header to use SPDX identifier

## [0.8.4] - 2026-09-26
### Changed
- Changed self-hosted runner to GitHub-hosted runner with container

## [0.8.3] - 2026-07-26
### Added
- Dev Container
### Fixed
- Typo is GitHub URL in User Guide
### Changed
- Improvements to build.sbt to reduce customizations
- Improvements to Makefile reduce customizations
- Removed DEVELOPERS.md consolidate developer instructions in CWDG

## [0.8.0] - 2025-06-05
### Added
- Add support for formal verification
- Add helper object to support factory method instantiation
### Fixed
- 
### Changed
- 
