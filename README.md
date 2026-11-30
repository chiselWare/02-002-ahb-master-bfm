# AHB-Lite Master BFM

An AHB-Lite master Bus Functional Model (BFM) developed in Chisel.

## Description

This project is intended to provide an AHB-Lite master BFM for stimulating
and verifying AHB-Lite designs.

The repository was provisioned from the chiselWare DFF template.
Customization is in progress; the supplied DFF implementation and tests
are being adapted into the AHB-Lite master BFM.

Implemented features and verified behavior will be documented as
development progresses.

## Project Identification

| Item | Value |
| --- | --- |
| Organization ID | `02` |
| Team ID | `002` |
| Repository | `02-002-ahb-master-bfm` |
| Internal module name | `ahbmasterbfm` |
| Core class name | `AhbMasterBfm` |
| Scala package | `org.chiselware.cores.o02.t002.ahbmasterbfm` |
| Development version | `0.1.0` |

## Getting Started

### Development Environment

Development uses the chiselWare Standard Software Environment (SSE).

The repository includes a `.devcontainer` configuration for VS Code.
With Docker running and the Microsoft Dev Containers extension installed,
open the repository and select:

`Dev Containers: Reopen in Container`

The project root is mounted at `/workspace` inside the container.

The current configuration uses:

`ghcr.io/chiselware/dev-full:0.8.0`

See the chiselWare Standard and Developers Guide in the
[chiselWare DevKit](https://github.com/chiselWare/devkit).

### Source and Documentation

The core's files are located under:

- Hardware: `modules/ahbmasterbfm/src/main/scala/`
- Tests: `modules/ahbmasterbfm/src/test/scala/`
- User-guide sources: `modules/ahbmasterbfm/docs/user-guide/`
- Generated artifacts: `modules/ahbmasterbfm/generated/`

[AHB-Lite Master BFM user guide](modules/ahbmasterbfm/docs/user-guide/AhbMasterBfm.pdf).

This development guide documents the implemented simulation driver, its verified test baseline, and remaining limitations.

### Build and Test Commands

Run commands from the repository root inside the SSE.

List the available Makefile targets:

```bash
make list
```

After the template customizations are complete, generate the configured
SystemVerilog designs with:

```bash
sbt "project core" "runMain org.chiselware.cores.o02.t002.ahbmasterbfm.Main"
```

Run the core's test suites with:

```bash
sbt "project core" test
```

The supplied simulation tests select Verilator. Test coverage and
verification results will be documented as the BFM is implemented.

### Synthesis and Timing Analysis

The template includes generation of SDC timing constraints, Yosys
synthesis scripts, and OpenSTA timing-analysis scripts.

The inherited configurations and constraints must be reviewed and
adapted for the BFM. No BFM area, timing, DFT, or synthesis results are
claimed at this stage.

## Simulation BFM Status

The simulation-only Scala driver currently supports aligned, full-width
SINGLE and INCR4 reads and writes, wait-state handling, error-response reporting,
and bounded timeouts.

One hundred thirty-one tests pass against dedicated test fixtures, covering
transactions, parameter and argument validation, timeouts, and signal
stability during stalls. A checker uses a passive bus monitor to compare
every bus beat against a transaction-level reference model through a
scoreboard, including seeded random traffic. Formatting and lint checks also pass.

A scoped Scoverage run measured 99.46% statement coverage and 100% branch
coverage for the driver, bus bundle, response class, and driver parameters.
The inherited DFF source files were excluded from that measurement.
These results do not represent crossbar coverage or full AHB-Lite
protocol compliance.

INCR4 burst support is implemented and tested. Other burst types and
integration with the crossbar remain pending.
The existing hardware generators still belong to the inherited DFF
example. The inherited DFF formal tests have been removed; no formal
verification results are claimed for the simulation BFM.

## Running the BFM Regression

From the repository root inside the development container, run:

```bash
bash scripts/regress-bfm.sh
```

The script checks Scala formatting and lint, runs the five BFM simulation
suites with scoped code coverage, and builds the user-guide PDF.

Logs are written to:

```text
modules/ahbmasterbfm/generated/bfm-regression/
```

The HTML coverage report is available at:

```text
modules/ahbmasterbfm/generated/scalaCoverage/scoverage-report/index.html
```

This regression covers the simulation BFM and its dedicated fixtures.
It does not verify the crossbar or run synthesis and IP Factory packaging.

## Project Team

- Abdelrahman Salem
- Hashir Naved
- Nessma Mohdy
- Zahwa Fatima

## Template Attribution

Based on the chiselWare DFF template by Warren Savage
([@twsavage59](https://github.com/twsavage59)).

## License

See [LICENSE.MD](LICENSE.MD).
