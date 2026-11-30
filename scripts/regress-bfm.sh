#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Rocksavage
# SPDX-License-Identifier: Apache-2.0

set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

report_dir="modules/ahbmasterbfm/generated/bfm-regression"
guide_dir="modules/ahbmasterbfm/docs/user-guide"
mkdir -p "$report_dir"

echo "Checking Scala formatting and lint"

sbt \
  "project core" \
  "Compile / scalafmtCheck" \
  "Test / scalafmtCheck" \
  "Compile / scalafixAll --check" \
  "Test / scalafixAll --check" \
  2>&1 | tee "$report_dir/lint.log"

echo "Running BFM tests with scoped coverage"

# These settings apply only to this sbt invocation.
# Compile instruments the reusable simulation code; Test retains the fixtures.
sbt \
  "project core" \
  'set libraryDependencies += "edu.berkeley.cs" %% "chiseltest" % "5.0.2"' \
  'set Compile / unmanagedSources ++= Seq("AhbMasterBfmDriver.scala", "AhbMasterBfmDriverParams.scala", "AhbMasterBfmBurstDriver.scala").map(n => baseDirectory.value / "src/test/scala/org/chiselware/cores/o02/t002/ahbmasterbfm" / n)' \
  'set Test / unmanagedSources := (Test / unmanagedSources).value.filterNot(f => Set("AhbMasterBfmDriver.scala", "AhbMasterBfmDriverParams.scala", "AhbMasterBfmBurstDriver.scala").contains(f.getName))' \
  'set Compile / sourceDirectories += baseDirectory.value / "src/test/scala"' \
  'set coverageExcludedFiles := ".*AhbMasterBfm;.*AhbMasterBfmParams"' \
  clean \
  coverage \
  "testOnly *AhbMasterBfmDriverTest *AhbMasterBfmDriverSafetyTest *AhbMasterBfmStabilityTest *AhbMasterBfmBurstTest *AhbMasterBfmBurstSafetyTest *AhbMasterBfmReferenceModelTest *AhbMasterBfmScoreboardTest *AhbMasterBfmCheckerTest *AhbMasterBfmMonitorTest" \
  coverageReport \
  2>&1 | tee "$report_dir/coverage.log"

echo "Building the BFM user guide"

(
  cd "$guide_dir"
  pdflatex -interaction=nonstopmode -halt-on-error AhbMasterBfm.tex
  pdflatex -interaction=nonstopmode -halt-on-error AhbMasterBfm.tex
) 2>&1 | tee "$report_dir/user-guide.log"

echo "BFM regression completed successfully."
echo "Logs: $report_dir"
echo "Coverage: modules/ahbmasterbfm/generated/scalaCoverage/scoverage-report/index.html"
