// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

/** Test-only fixture that stalls either address acceptance or data completion.
  *
  * The cycle counter lets tests verify that the driver times out within its
  * configured bound.
  */
class AhbMasterBfmStallHarness(
    p: AhbMasterBfmDriverParams,
    stallAddress: Boolean)
    extends Module {

  val io = IO(new Bundle {
    val bus = Flipped(new AhbMasterBfmPort(p))
    val cycles = Output(UInt(32.W))
  })

  private val accepted = RegInit(false.B)
  private val cycles = RegInit(0.U(32.W))

  cycles := cycles + 1.U
  io.cycles := cycles

  io.bus.hreadyout := !stallAddress.B && !accepted
  io.bus.hrdata := 0.U
  io.bus.hresp := false.B

  when(io.bus.hreadyout && io.bus.htrans(1)) {
    accepted := true.B
  }
}

class AhbMasterBfmDriverSafetyTest extends AnyFlatSpec
    with ChiselScalatestTester {

  behavior of "AHB driver parameter validation"

  it should "reject address widths outside the supported range" in {
    for (width <- Seq(-1, 0, 15, 33)) {
      assertThrows[IllegalArgumentException] {
        AhbMasterBfmDriverParams(addrWidth = width)
      }
    }
  }

  it should "reject unsupported data widths" in {
    for (width <- Seq(-1, 0, 7, 9, 24, 64)) {
      assertThrows[IllegalArgumentException] {
        AhbMasterBfmDriverParams(dataWidth = width)
      }
    }
  }

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    behavior of s"AHB driver argument validation ($configName)"

    it should "reject invalid arguments before advancing the clock" in {
      test(
        new AhbMasterBfmDriverHarness(
          p = p,
          waitCycles = 0
        )
      ).withAnnotations(
        Seq(
          VerilatorBackendAnnotation,
          TargetDirAnnotation(
            s"modules/ahbmasterbfm/generated/driverSafety/$configName"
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

        // Establish a valid stored value before rejected transactions.
        assert(
          !driver.write(
            address = BigInt(0),
            data = BigInt(1)
          ).error
        )
        dut.io.bus.htrans.expect(0.U)

        // Invalid requests must fail before driving a new address phase.
        assertThrows[IllegalArgumentException] {
          driver.read(address = BigInt(-1))
        }
        dut.io.bus.htrans.expect(0.U)

        assertThrows[IllegalArgumentException] {
          driver.read(address = BigInt(1) << p.addrWidth)
        }
        dut.io.bus.htrans.expect(0.U)

        // An 8-bit bus has one-byte transfers, so every byte address
        // is aligned. Wider buses must reject address 1.
        if (p.dataWidth > 8) {
          assertThrows[IllegalArgumentException] {
            driver.read(address = BigInt(1))
          }
          dut.io.bus.htrans.expect(0.U)
        }

        assertThrows[IllegalArgumentException] {
          driver.write(
            address = BigInt(0),
            data = BigInt(-1)
          )
        }
        dut.io.bus.htrans.expect(0.U)

        assertThrows[IllegalArgumentException] {
          driver.write(
            address = BigInt(0),
            data = BigInt(1) << p.dataWidth
          )
        }
        dut.io.bus.htrans.expect(0.U)

        for (limit <- Seq(0, -1)) {
          assertThrows[IllegalArgumentException] {
            new AhbMasterBfmDriver(
              bus = dut.io.bus,
              clock = dut.clock,
              p = p,
              timeoutCycles = limit
            )
          }
        }

        // Rejected requests must not corrupt storage or prevent reuse.
        val recovered = driver.read(address = BigInt(0))
        assert(!recovered.error)
        assert(recovered.data == BigInt(1))
      }
    }
  }

  for (stallAddress <- Seq(true, false)) {
    val phase =
      if (stallAddress)
        "address acceptance"
      else
        "data completion"

    behavior of s"AHB driver timeout during $phase"

    it should "stop after the configured number of waiting cycles" in {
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
            s"modules/ahbmasterbfm/generated/driverSafety/stall_$stallAddress"
          )
        )
      ) { dut =>
        val driver =
          new AhbMasterBfmDriver(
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
          driver.read(address = BigInt(0))
        }

        val elapsed = dut.io.cycles.peek().litValue - start
        val expected =
          if (stallAddress)
            limit
          else
            limit + 1

        assert(failure.getMessage.contains(s"AHB timeout during $phase"))
        assert(elapsed == BigInt(expected))

        // A timeout aborts this test transaction. Reset the fixture
        // before attempting any further transactions on this interface.
      }
    }
  }
}
