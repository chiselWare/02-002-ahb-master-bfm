// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._

/** Bus signals viewed from an AHB-Lite master.
  *
  * A hardware test harness uses Flipped on this bundle so that the simulation
  * driver can poke the master-driven signals.
  */
class AhbMasterBfmPort(p: AhbMasterBfmDriverParams) extends Bundle {
  val haddr = Output(UInt(p.addrWidth.W))
  val htrans = Output(UInt(2.W))
  val hwrite = Output(Bool())
  val hsize = Output(UInt(3.W))
  val hburst = Output(UInt(3.W))
  val hwdata = Output(UInt(p.dataWidth.W))

  val hrdata = Input(UInt(p.dataWidth.W))
  val hreadyout = Input(Bool())
  val hresp = Input(Bool())
}

/** Result sampled at transfer completion.
  *
  * Read data is only meaningful for a successful read.
  */
case class AhbMasterBfmResponse(
    data: BigInt,
    error: Boolean)

/** Simulation-only driver for one master interface.
  *
  * Calls are blocking and must not execute concurrently on the same port. This
  * initial driver supports SINGLE bursts with aligned, full-width transfers. It
  * uses the DUT clock supplied by the test.
  */
class AhbMasterBfmDriver(
    bus: AhbMasterBfmPort,
    clock: Clock,
    p: AhbMasterBfmDriverParams,
    timeoutCycles: Int = 100) {

  require(timeoutCycles >= 1, "timeoutCycles must be positive")

  private val bytesPerTransfer = p.dataWidth / 8
  private val transferSize =
    Integer.numberOfTrailingZeros(bytesPerTransfer)
  private val addressLimit = BigInt(1) << p.addrWidth
  private val dataLimit = BigInt(1) << p.dataWidth

  /** Set master outputs to a known idle state before resetting the DUT. */
  def initialize(): Unit = {
    bus.haddr.poke(0.U)
    bus.htrans.poke(0.U)
    bus.hwrite.poke(false.B)
    bus.hsize.poke(transferSize.U)
    bus.hburst.poke(0.U)
    bus.hwdata.poke(0.U)
  }

  private def checkAddress(address: BigInt): Unit = {
    require(
      address >= 0 && address < addressLimit,
      "address must fit addrWidth"
    )
    require(
      address % bytesPerTransfer == 0,
      "address must be aligned to the full transfer width"
    )
  }

  private def awaitReady(phase: String): Unit = {
    var elapsed = 0
    while (!bus.hreadyout.peek().litToBoolean) {
      if (elapsed >= timeoutCycles) {
        throw new AssertionError(s"AHB timeout during $phase")
      }
      clock.step()
      elapsed += 1
    }
  }

  private def transfer(
      address: BigInt,
      write: Boolean,
      data: BigInt
    ): AhbMasterBfmResponse = {
    checkAddress(address)
    require(data >= 0 && data < dataLimit, "data must fit dataWidth")

    // Address phase: NONSEQ and SINGLE.
    bus.haddr.poke(address.U)
    bus.htrans.poke(2.U)
    bus.hwrite.poke(write.B)
    bus.hsize.poke(transferSize.U)
    bus.hburst.poke(0.U)
    bus.hwdata.poke(data.U)

    awaitReady("address acceptance")
    clock.step()

    // No following transfer is pipelined. Keep write data stable
    // throughout the current data phase and any inserted wait states.
    bus.htrans.poke(0.U)

    awaitReady("data completion")
    val result = AhbMasterBfmResponse(
      data = bus.hrdata.peek().litValue,
      error = bus.hresp.peek().litToBoolean
    )
    clock.step()

    result
  }

  def read(address: BigInt): AhbMasterBfmResponse =
    transfer(address = address, write = false, data = BigInt(0))

  def write(
      address: BigInt,
      data: BigInt
    ): AhbMasterBfmResponse =
    transfer(address = address, write = true, data = data)
}
