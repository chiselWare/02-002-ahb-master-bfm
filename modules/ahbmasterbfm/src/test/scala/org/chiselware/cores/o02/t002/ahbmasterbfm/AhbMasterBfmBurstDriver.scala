// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._

import scala.collection.mutable.ArrayBuffer

/** Simulation driver supporting SINGLE transfers and INCR4 bursts.
  *
  * SINGLE operations and initialization are inherited from the base driver.
  * Burst operations return one response per completed beat, including an
  * errored beat. A burst stops immediately after that error response.
  *
  * Operations must not execute concurrently on the same interface. Reset the
  * test fixture after a timeout before reusing the interface.
  */
class AhbMasterBfmBurstDriver(
    bus: AhbMasterBfmPort,
    clock: Clock,
    p: AhbMasterBfmDriverParams,
    timeoutCycles: Int = 100)
    extends AhbMasterBfmDriver(
      bus = bus,
      clock = clock,
      p = p,
      timeoutCycles = timeoutCycles
    ) {

  private val stride = p.dataWidth / 8
  private val size = Integer.numberOfTrailingZeros(stride)
  private val addressLimit = BigInt(1) << p.addrWidth
  private val dataLimit = BigInt(1) << p.dataWidth

  private def checkBurst(
      address: BigInt,
      data: Seq[BigInt]
    ): Unit = {
    require(data.length == 4, "INCR4 requires exactly four beats")
    require(
      address >= 0 && address < addressLimit,
      "burst start address must fit addrWidth"
    )
    require(
      address % stride == 0,
      "burst address must be aligned to the full transfer width"
    )

    val lastByte = address + BigInt(4 * stride) - 1
    require(lastByte < addressLimit, "burst must fit the address space")
    require(
      address / 1024 == lastByte / 1024,
      "INCR4 must not cross a 1 KB boundary"
    )

    require(
      data.forall(value => value >= 0 && value < dataLimit),
      "every data value must fit dataWidth"
    )
  }

  private def waitForAddress(): Unit = {
    var elapsed = 0
    while (!bus.hreadyout.peek().litToBoolean) {
      if (elapsed >= timeoutCycles) {
        throw new AssertionError("AHB timeout during burst address acceptance")
      }
      clock.step()
      elapsed += 1
    }
  }

  private def burst(
      address: BigInt,
      write: Boolean,
      data: Seq[BigInt]
    ): Vector[AhbMasterBfmResponse] = {
    checkBurst(address = address, data = data)

    // Present the first address. There is no previous data phase
    // belonging to this operation yet.
    bus.haddr.poke(address.U)
    bus.htrans.poke(2.U)
    bus.hwrite.poke(write.B)
    bus.hsize.poke(size.U)
    bus.hburst.poke(3.U)
    bus.hwdata.poke(0.U)

    waitForAddress()
    clock.step()

    val responses = ArrayBuffer.empty[AhbMasterBfmResponse]
    var beat = 0
    var failed = false

    while (beat < 4 && !failed) {
      // Data belongs to the accepted address from the preceding phase.
      bus.hwdata.poke(data(beat).U)

      // Pipeline the next address while the current data phase runs.
      // The final beat has no following transfer.
      if (beat < 3) {
        bus.haddr.poke((address + BigInt((beat + 1) * stride)).U)
        bus.htrans.poke(3.U)
      } else {
        bus.htrans.poke(0.U)
      }

      var elapsed = 0
      var errorSeen = false

      while (!bus.hreadyout.peek().litToBoolean) {
        if (bus.hresp.peek().litToBoolean) {
          // Cancel the pending next transfer during the first
          // cycle of a two-cycle ERROR response.
          errorSeen = true
          bus.htrans.poke(0.U)
        }

        if (elapsed >= timeoutCycles) {
          throw new AssertionError("AHB timeout during burst data completion")
        }

        clock.step()
        elapsed += 1
      }

      failed = errorSeen || bus.hresp.peek().litToBoolean
      if (failed) {
        bus.htrans.poke(0.U)
      }

      responses += AhbMasterBfmResponse(
        data = bus.hrdata.peek().litValue,
        error = failed
      )

      // Complete this data phase and, on success, accept the
      // pipelined next address on the same clock edge.
      clock.step()
      beat += 1
    }

    responses.toVector
  }

  def readIncr4(address: BigInt): Vector[AhbMasterBfmResponse] =
    burst(
      address = address,
      write = false,
      data = Seq.fill(4)(BigInt(0))
    )

  def writeIncr4(
      address: BigInt,
      data: Seq[BigInt]
    ): Vector[AhbMasterBfmResponse] =
    burst(address = address, write = true, data = data)
}
