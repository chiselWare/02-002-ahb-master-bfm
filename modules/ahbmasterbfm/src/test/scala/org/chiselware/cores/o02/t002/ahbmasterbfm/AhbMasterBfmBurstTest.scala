// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

/** Test-only pipelined responder for SINGLE and INCR4 transfers.
  *
  * An optional storage index produces a two-cycle ERROR response. Accepted
  * addresses are counted to detect unwanted transfers after burst cancellation.
  */
class AhbMasterBfmBurstHarness(
    p: AhbMasterBfmDriverParams,
    waitCycles: Int,
    errorIndex: Int)
    extends Module {

  require(waitCycles >= 0 && waitCycles <= 100)
  require(errorIndex >= -1 && errorIndex < 16)

  val io = IO(new Bundle {
    val bus = Flipped(new AhbMasterBfmPort(p))
    val accepted = Output(UInt(32.W))
  })

  private val stride = p.dataWidth / 8
  private val size = Integer.numberOfTrailingZeros(stride)
  private val memory = RegInit(
    VecInit(Seq.fill(16)(0.U(p.dataWidth.W)))
  )

  private val active = RegInit(false.B)
  private val remaining = RegInit(0.U(8.W))
  private val savedIndex = RegInit(0.U(4.W))
  private val savedWrite = RegInit(false.B)
  private val savedError = RegInit(false.B)
  private val accepted = RegInit(0.U(32.W))

  private val burstRemaining = RegInit(0.U(3.W))
  private val lastAddress = RegInit(0.U(p.addrWidth.W))

  private val wordAddress = io.bus.haddr >> size
  private val selectedError =
    if (errorIndex < 0)
      false.B
    else
      wordAddress === errorIndex.U

  private val valid =
    wordAddress < 16.U &&
      (io.bus.haddr % stride.U) === 0.U &&
      io.bus.hsize === size.U &&
      (io.bus.hburst === 0.U || io.bus.hburst === 3.U)

  private val requestError = !valid || selectedError

  io.accepted := accepted
  io.bus.hreadyout := !active || remaining === 0.U
  io.bus.hresp := active && savedError && remaining <= 1.U
  io.bus.hrdata := Mux(
    active && !savedError,
    memory(savedIndex),
    0.U
  )

  // Complete the current data phase.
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

  when(io.bus.hresp) {
    burstRemaining := 0.U
  }

  // Accept the next address, potentially on the same edge that
  // completes the preceding data phase.
  when(io.bus.hreadyout && io.bus.htrans(1)) {
    when(io.bus.hburst === 3.U) {
      when(io.bus.htrans === 2.U) {
        assert(burstRemaining === 0.U, "previous burst was not completed")
        burstRemaining := 3.U
      }.otherwise {
        assert(burstRemaining =/= 0.U, "SEQ without an active INCR4 burst")
        assert(
          io.bus.haddr === lastAddress + stride.U,
          "burst address did not increment by the transfer size"
        )
        burstRemaining := burstRemaining - 1.U
      }
    }.otherwise {
      assert(io.bus.htrans === 2.U, "SINGLE must start with NONSEQ")
    }

    lastAddress := io.bus.haddr
    accepted := accepted + 1.U
    active := true.B
    savedIndex := wordAddress % 16.U
    savedWrite := io.bus.hwrite
    savedError := requestError
    remaining := Mux(
      requestError,
      (waitCycles + 1).U,
      waitCycles.U
    )
  }

  // Monitor normal wait states, allowing cancellation after ERROR.
  private val historyValid = RegInit(false.B)
  historyValid := true.B

  private val previousStall = RegNext(!io.bus.hreadyout)
  private val previousError = RegNext(io.bus.hresp)
  private val previousActive = RegNext(active)
  private val previousWrite = RegNext(savedWrite)

  private val previousAddress = RegNext(io.bus.haddr)
  private val previousTransfer = RegNext(io.bus.htrans)
  private val previousDirection = RegNext(io.bus.hwrite)
  private val previousSize = RegNext(io.bus.hsize)
  private val previousBurst = RegNext(io.bus.hburst)
  private val previousData = RegNext(io.bus.hwdata)

  when(historyValid && previousStall && !previousError) {
    assert(io.bus.haddr === previousAddress, "address changed during wait")
    assert(
      (
        (io.bus.htrans === previousTransfer) ||
          (
            io.bus.hresp &&
              !io.bus.hreadyout &&
              previousTransfer(1) &&
              io.bus.htrans === 0.U
          )
      ),
      "HTRANS changed during wait without ERROR cancellation"
    )
    assert(io.bus.hwrite === previousDirection, "HWRITE changed during wait")
    assert(io.bus.hsize === previousSize, "HSIZE changed during wait")
    assert(io.bus.hburst === previousBurst, "HBURST changed during wait")
  }

  when(historyValid && previousStall && previousActive && previousWrite) {
    assert(io.bus.hwdata === previousData, "write data changed during wait")
  }
}

class AhbMasterBfmBurstTest extends AnyFlatSpec
    with ChiselScalatestTester {

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    for (waits <- Seq(0, 2)) {
      behavior of s"INCR4 driver ($configName, waits=$waits)"

      it should "pipeline four writes and reads with incrementing addresses" in {
        test(
          new AhbMasterBfmBurstHarness(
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
        new AhbMasterBfmBurstHarness(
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
