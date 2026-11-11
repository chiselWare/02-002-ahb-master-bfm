// SPDX-FileCopyrightText: 2026 Rocksavage
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chiseltest._
import chiseltest.formal._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.Tag
import org.scalatest.flatspec.AnyFlatSpec

/** Tag to allow formal tests to be run separately from simulation tests.
  *
  * sbt "testOnly * -- -l FormalTest" (exclude formal)
  *
  * sbt "testOnly * -- -n FormalTest" (formal only)
  */
object FormalTest extends Tag("FormalTest")

/** Formal test spec for AhbMasterBfm.
  *
  * BoundedCheck(k): BMC for k cycles after reset. Increase for deeper cores.
  *
  * Runs across all simConfigMap entries — one property set, all configs
  */
class AhbMasterBfmFormalTest extends AnyFlatSpec with ChiselScalatestTester
    with Formal {

  val bound = BoundedCheck(10)

  behavior of "AhbMasterBfm formal"

  for ((configName, config) <- AhbMasterBfmParams.simConfigMap) {
    it should s"pass all formal properties ($configName)" taggedAs FormalTest in {
      verify(
        new AhbMasterBfmFormalTb(config),
        Seq(
          bound,
          TargetDirAnnotation(
            s"modules/ahbmasterbfm/generated/formal/$configName"
          )
        )
      )
    }
  }
}
