// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

/** Small test-only responder with sixteen full-width storage locations.
  *
  * This is a driver test fixture, not the crossbar implementation. Invalid
  * addresses produce a two-cycle ERROR response after any additional configured
  * wait states.
  */
class AhbMasterBfmDriverHarness(
    p: AhbMasterBfmDriverParams,
    waitCycles: Int)
    extends Module {

  require(waitCycles >= 0 && waitCycles <= 100)

  val io = IO(new Bundle {
    val bus = Flipped(new AhbMasterBfmPort(p))
  })

  private val bytesPerTransfer = p.dataWidth / 8
  private val transferSize =
    Integer.numberOfTrailingZeros(bytesPerTransfer)

  private val memory = RegInit(
    VecInit(Seq.fill(16)(0.U(p.dataWidth.W)))
  )
  private val active = RegInit(false.B)
  private val remaining = RegInit(0.U(8.W))
  private val savedWrite = RegInit(false.B)
  private val savedIndex = RegInit(0.U(4.W))
  private val savedError = RegInit(false.B)

  private val wordAddress = io.bus.haddr >> transferSize
  private val aligned = (io.bus.haddr % bytesPerTransfer.U) === 0.U
  private val validRequest =
    wordAddress < 16.U &&
      aligned &&
      io.bus.hsize === transferSize.U &&
      io.bus.hburst === 0.U

  io.bus.hreadyout := !active || remaining === 0.U
  io.bus.hresp := active && savedError && remaining <= 1.U
  io.bus.hrdata := Mux(
    active && !savedError,
    memory(savedIndex),
    0.U
  )

  when(active) {
    when(remaining =/= 0.U) {
      remaining := remaining - 1.U
    }.otherwise {
      when(savedWrite && !savedError) {
        memory(savedIndex) := io.bus.hwdata
      }
      active := false.B
    }
  }

  when(io.bus.hreadyout && io.bus.htrans(1)) {
    active := true.B
    savedWrite := io.bus.hwrite
    savedIndex := (wordAddress % 16.U)
    savedError := !validRequest
    remaining := Mux(
      validRequest,
      waitCycles.U,
      (waitCycles + 1).U
    )
  }
}

class AhbMasterBfmDriverTest extends AnyFlatSpec
    with ChiselScalatestTester {

  for (
    (configName, p) <- AhbMasterBfmDriverParams.simConfigMap;
    waits <- Seq(0, 3)
  ) {
    behavior of s"AHB simulation driver ($configName, waits=$waits)"

    it should "read and write storage and report unmapped accesses" in {
      test(new AhbMasterBfmDriverHarness(p = p, waitCycles = waits))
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
