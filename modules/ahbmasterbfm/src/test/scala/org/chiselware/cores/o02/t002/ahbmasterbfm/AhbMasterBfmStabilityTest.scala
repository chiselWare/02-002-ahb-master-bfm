// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

/** Test-only wrapper that adds initial address backpressure and monitors signal
  * stability around the existing storage responder.
  *
  * These assertions exercise successful SINGLE transfers. They do not define
  * behavior for bursts or error-terminated pipelined transfers.
  */
class AhbMasterBfmStabilityHarness(p: AhbMasterBfmDriverParams)
    extends Module {

  val io = IO(new Bundle {
    val bus = Flipped(new AhbMasterBfmPort(p))
    val addressStalls = Output(UInt(32.W))
    val writeDataStalls = Output(UInt(32.W))
  })

  private val responder = Module(
    new AhbMasterBfmDriverHarness(
      p = p,
      waitCycles = 3
    )
  )

  // Initially prevent address acceptance for three clock cycles.
  private val startup = RegInit(0.U(2.W))
  private val addressOpen = startup === 3.U

  when(!addressOpen) {
    startup := startup + 1.U
  }

  responder.io.bus.haddr := io.bus.haddr
  responder.io.bus.htrans := Mux(addressOpen, io.bus.htrans, 0.U)
  responder.io.bus.hwrite := io.bus.hwrite
  responder.io.bus.hsize := io.bus.hsize
  responder.io.bus.hburst := io.bus.hburst
  responder.io.bus.hwdata := io.bus.hwdata

  io.bus.hrdata := responder.io.bus.hrdata
  io.bus.hresp := responder.io.bus.hresp
  io.bus.hreadyout := addressOpen && responder.io.bus.hreadyout

  private val addressCount = RegInit(0.U(32.W))
  private val writeWaitCount = RegInit(0.U(32.W))

  io.addressStalls := addressCount
  io.writeDataStalls := writeWaitCount

  private val addressWaiting =
    !io.bus.hreadyout && io.bus.htrans(1)

  // This driver issues IDLE during the data phase because it does
  // not pipeline a following transfer.
  private val writeDataWaiting =
    addressOpen &&
      !io.bus.hreadyout &&
      io.bus.htrans === 0.U &&
      io.bus.hwrite

  when(addressWaiting) {
    addressCount := addressCount + 1.U
  }

  when(writeDataWaiting) {
    writeWaitCount := writeWaitCount + 1.U
  }

  private val historyValid = RegInit(false.B)
  historyValid := true.B

  private val previousAddressWaiting = RegNext(addressWaiting)
  private val previousWriteDataWaiting = RegNext(writeDataWaiting)

  private val previousAddress = RegNext(io.bus.haddr)
  private val previousTransfer = RegNext(io.bus.htrans)
  private val previousWrite = RegNext(io.bus.hwrite)
  private val previousSize = RegNext(io.bus.hsize)
  private val previousBurst = RegNext(io.bus.hburst)
  private val previousWriteData = RegNext(io.bus.hwdata)

  when(historyValid && previousAddressWaiting) {
    assert(
      io.bus.haddr === previousAddress,
      "address changed while address acceptance was stalled"
    )
    assert(
      io.bus.htrans === previousTransfer,
      "transfer type changed while address acceptance was stalled"
    )
    assert(
      io.bus.hwrite === previousWrite,
      "transfer direction changed while address acceptance was stalled"
    )
    assert(
      io.bus.hsize === previousSize,
      "transfer size changed while address acceptance was stalled"
    )
    assert(
      io.bus.hburst === previousBurst,
      "burst type changed while address acceptance was stalled"
    )
  }

  when(historyValid && previousWriteDataWaiting) {
    assert(
      io.bus.hwdata === previousWriteData,
      "write data changed during a stalled data phase"
    )
  }
}

class AhbMasterBfmStabilityTest extends AnyFlatSpec
    with ChiselScalatestTester {

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    behavior of s"AHB driver signal stability ($configName)"

    it should "hold signals stable through address and data stalls" in {
      test(new AhbMasterBfmStabilityHarness(p))
        .withAnnotations(
          Seq(
            VerilatorBackendAnnotation,
            TargetDirAnnotation(
              s"modules/ahbmasterbfm/generated/driverStability/$configName"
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
            mask,
            BigInt(0),
            BigInt("a5a5a5a5", 16) & mask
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

          // Prevent vacuous success: the monitored stall conditions
          // must actually have occurred.
          assert(dut.io.addressStalls.peek().litValue >= BigInt(3))
          assert(dut.io.writeDataStalls.peek().litValue >= BigInt(9))
        }
    }
  }
}
