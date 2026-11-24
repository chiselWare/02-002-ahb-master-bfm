// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

class AhbMasterBfmBurstSafetyTest extends AnyFlatSpec
    with ChiselScalatestTester {

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    behavior of s"INCR4 argument validation ($configName)"

    it should "reject invalid requests without accepting any addresses" in {
      test(
        new AhbMasterBfmBurstHarness(
          p = p,
          waitCycles = 0,
          errorIndex = -1
        )
      ).withAnnotations(
        Seq(
          VerilatorBackendAnnotation,
          TargetDirAnnotation(
            s"modules/ahbmasterbfm/generated/burstSafety/$configName/arguments"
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

        val stride = p.dataWidth / 8
        val addressLimit = BigInt(1) << p.addrWidth
        val dataLimit = BigInt(1) << p.dataWidth
        val validData = Seq.fill(4)(BigInt(1))

        for (length <- Seq(0, 3, 5)) {
          assertThrows[IllegalArgumentException] {
            driver.writeIncr4(
              address = BigInt(0),
              data = Seq.fill(length)(BigInt(1))
            )
          }
        }

        for (
          address <- Seq(
            BigInt(-1),
            addressLimit,
            addressLimit - stride,
            BigInt(1024 - stride)
          )
        ) {
          assertThrows[IllegalArgumentException] {
            driver.readIncr4(address = address)
          }
        }

        if (stride > 1) {
          assertThrows[IllegalArgumentException] {
            driver.readIncr4(address = BigInt(1))
          }
        }

        for (badValue <- Seq(BigInt(-1), dataLimit)) {
          assertThrows[IllegalArgumentException] {
            driver.writeIncr4(
              address = BigInt(0),
              data = Seq(BigInt(1), BigInt(2), BigInt(3), badValue)
            )
          }
        }

        dut.io.accepted.expect(0.U)
        dut.io.bus.htrans.expect(0.U)

        // Rejected arguments must leave the interface usable.
        val result = driver.writeIncr4(
          address = BigInt(0),
          data = validData
        )
        assert(result.length == 4)
        assert(result.forall(response => !response.error))
        dut.io.accepted.expect(4.U)
      }
    }

    for (errorBeat <- Seq(0, 3)) {
      behavior of s"INCR4 error at beat $errorBeat ($configName)"

      it should
        "terminate reads and writes and permit a later SINGLE transfer" in {
          test(
            new AhbMasterBfmBurstHarness(
              p = p,
              waitCycles = 2,
              errorIndex = errorBeat
            )
          ).withAnnotations(
            Seq(
              VerilatorBackendAnnotation,
              TargetDirAnnotation(
                s"modules/ahbmasterbfm/generated/burstSafety/$configName/error_$errorBeat"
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

            val values = Seq(BigInt(1), BigInt(2), BigInt(3), BigInt(4))
            val completedBeats = errorBeat + 1

            val written = driver.writeIncr4(
              address = BigInt(0),
              data = values
            )
            assert(written.length == completedBeats)
            assert(written.dropRight(1).forall(response => !response.error))
            assert(written.last.error)
            dut.io.accepted.expect(completedBeats.U)

            val read = driver.readIncr4(address = BigInt(0))
            assert(read.length == completedBeats)
            assert(read.dropRight(1).forall(response => !response.error))
            assert(read.last.error)
            assert(
              read.dropRight(1).map(_.data) == values.take(errorBeat).toVector
            )
            dut.io.accepted.expect((2 * completedBeats).U)

            // Index 15 is outside either burst and is not the error index.
            val recoveryAddress = BigInt(15 * (p.dataWidth / 8))
            val recovered = driver.read(address = recoveryAddress)
            assert(!recovered.error)
            assert(recovered.data == BigInt(0))
            dut.io.accepted.expect((2 * completedBeats + 1).U)
          }
        }
    }
  }

  for (stallAddress <- Seq(true, false)) {
    val phase =
      if (stallAddress)
        "address acceptance"
      else
        "data completion"

    behavior of s"INCR4 timeout during $phase"

    it should "stop within its configured waiting limit" in {
      val p = AhbMasterBfmDriverParams()
      val limit = 3

      test(
        new AhbMasterBfmStallHarness(
          p = p,
          stallAddress = stallAddress
        )
      ).withAnnotations(
        Seq(
          VerilatorBackendAnnotation,
          TargetDirAnnotation(
            s"modules/ahbmasterbfm/generated/burstSafety/stall_$stallAddress"
          )
        )
      ) { dut =>
        val driver =
          new AhbMasterBfmBurstDriver(
            bus = dut.io.bus,
            clock = dut.clock,
            p = p,
            timeoutCycles = limit
          )

        driver.initialize()
        dut.reset.poke(true.B)
        dut.clock.step(2)
        dut.reset.poke(false.B)

        val start = dut.io.cycles.peek().litValue

        val failure = intercept[AssertionError] {
          driver.readIncr4(address = BigInt(0))
        }

        val elapsed = dut.io.cycles.peek().litValue - start
        val expected =
          if (stallAddress)
            limit
          else
            limit + 1

        assert(
          failure.getMessage.contains(s"AHB timeout during burst $phase")
        )
        assert(elapsed == BigInt(expected))

        // A timeout aborts this scenario. Reset before reusing the bus.
      }
    }
  }
}
