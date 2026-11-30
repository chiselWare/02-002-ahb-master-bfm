// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

class AhbMasterBfmDriverTest extends AnyFlatSpec
    with ChiselScalatestTester {

  for (
    (configName, p) <- AhbMasterBfmDriverParams.simConfigMap;
    waits <- Seq(0, 3)
  ) {
    behavior of s"AHB simulation driver ($configName, waits=$waits)"

    it should "read and write storage and report unmapped accesses" in {
      test(new AhbMasterBfmResponder(p = p, waitCycles = waits))
        .withAnnotations(
          Seq(
            VerilatorBackendAnnotation,
            TargetDirAnnotation(
              s"modules/ahbmasterbfm/generated/driver/$configName/waits_$waits"
            )
          )
        ) { dut =>
          val driver =
            new AhbMasterBfmDriver(
              bus = dut.io.bus,
              clock = dut.clock,
              p = p
            )

          driver.initialize()
          dut.reset.poke(true.B)
          dut.clock.step(2)
          dut.reset.poke(false.B)

          val mask = (BigInt(1) << p.dataWidth) - 1
          val stride = p.dataWidth / 8
          val values = Seq(
            BigInt(0),
            mask,
            BigInt("a5a5a5a5", 16) & mask,
            BigInt("5a5a5a5a", 16) & mask
          )

          for ((value, index) <- values.zipWithIndex) {
            val result = driver.write(
              address = BigInt(index * stride),
              data = value
            )
            assert(!result.error)
          }

          for ((expected, index) <- values.zipWithIndex) {
            val result = driver.read(
              address = BigInt(index * stride)
            )
            assert(!result.error)
            assert(result.data == expected)
          }

          val badAddress = BigInt(16 * stride)
          assert(driver.read(badAddress).error)
          assert(driver.write(address = badAddress, data = BigInt(1)).error)

          // A failed transfer must not prevent a subsequent valid one.
          val recovered = driver.read(BigInt(stride))
          assert(!recovered.error)
          assert(recovered.data == mask)
        }
    }
  }
}
