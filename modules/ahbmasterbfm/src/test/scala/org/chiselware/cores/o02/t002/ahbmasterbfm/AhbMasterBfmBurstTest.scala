// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

class AhbMasterBfmBurstTest extends AnyFlatSpec
    with ChiselScalatestTester {

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    for (waits <- Seq(0, 2)) {
      behavior of s"INCR4 driver ($configName, waits=$waits)"

      it should "pipeline four writes and reads with incrementing addresses" in {
        test(
          new AhbMasterBfmResponder(
            p = p,
            waitCycles = waits,
            errorIndex = -1
          )
        ).withAnnotations(
          Seq(
            VerilatorBackendAnnotation,
            TargetDirAnnotation(
              s"modules/ahbmasterbfm/generated/burst/$configName/waits_$waits"
            )
          )
        ) { dut =>
          val driver =
            new AhbMasterBfmBurstDriver(
              bus = dut.io.bus,
              clock = dut.clock,
              p = p
            )

          driver.initialize()
          dut.reset.poke(true.B)
          dut.clock.step(2)
          dut.reset.poke(false.B)

          val mask = (BigInt(1) << p.dataWidth) - 1
          val values = Seq(
            BigInt(0),
            mask,
            BigInt("a5a5a5a5", 16) & mask,
            BigInt("5a5a5a5a", 16) & mask
          )

          // Reject invalid burst requests before touching the bus.
          assertThrows[IllegalArgumentException] {
            driver.writeIncr4(
              address = BigInt(0),
              data = values.take(3)
            )
          }
          assertThrows[IllegalArgumentException] {
            driver.readIncr4(
              address = BigInt(1024 - p.dataWidth / 8)
            )
          }
          dut.io.accepted.expect(0.U)

          val written = driver.writeIncr4(
            address = BigInt(0),
            data = values
          )
          assert(written.length == 4)
          assert(written.forall(result => !result.error))

          val read = driver.readIncr4(address = BigInt(0))
          assert(read.length == 4)
          assert(read.forall(result => !result.error))
          assert(read.map(_.data) == values.toVector)
          dut.io.accepted.expect(8.U)
        }
      }
    }

    behavior of s"INCR4 error cancellation ($configName)"

    it should "stop on the second beat and cancel the pending third address" in {
      test(
        new AhbMasterBfmResponder(
          p = p,
          waitCycles = 2,
          errorIndex = 1
        )
      ).withAnnotations(
        Seq(
          VerilatorBackendAnnotation,
          TargetDirAnnotation(
            s"modules/ahbmasterbfm/generated/burst/$configName/error"
          )
        )
      ) { dut =>
        val driver =
          new AhbMasterBfmBurstDriver(
            bus = dut.io.bus,
            clock = dut.clock,
            p = p
          )

        driver.initialize()
        dut.reset.poke(true.B)
        dut.clock.step(2)
        dut.reset.poke(false.B)

        val result = driver.writeIncr4(
          address = BigInt(0),
          data = Seq(BigInt(1), BigInt(2), BigInt(3), BigInt(4))
        )

        assert(result.length == 2)
        assert(!result.head.error)
        assert(result.last.error)
        dut.io.accepted.expect(2.U)

        // The canceled third beat must not have modified storage.
        val untouched = driver.read(address = BigInt(2 * (p.dataWidth / 8)))
        assert(!untouched.error)
        assert(untouched.data == BigInt(0))

        // A subsequent SINGLE access must still work.
        val first = driver.read(address = BigInt(0))
        assert(!first.error)
        assert(first.data == BigInt(1))
      }
    }
  }
}
