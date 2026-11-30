// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._

import scala.collection.mutable

/** Passive bus monitor that records every completed AHB beat.
  *
  * The monitor runs in a forked ChiselTest thread in the Monitor region, so it
  * samples the bus after the driver's pokes for each cycle. It only peeks and
  * never drives the bus.
  *
  * An address phase is accepted when HREADYOUT is high and HTRANS is NONSEQ or
  * SEQ. The matching data phase completes on the next cycle in which HREADYOUT
  * is high. The beat is then recorded with HWDATA for a write or HRDATA for a
  * read, and with HRESP as the error status.
  *
  * Create the monitor after reset, and stop it before the test ends. Creating
  * the monitor advances the clock by one cycle.
  *
  * Drive the bus from a thread other than the one that created the monitor.
  * ChiselTest allows a Monitor-region thread to peek signals poked by other
  * threads, but not signals its own parent thread pokes after creating it.
  * AhbMasterBfmChecker does this for each operation.
  */
class AhbMasterBfmMonitor(
    bus: AhbMasterBfmPort,
    clock: Clock) {

  private val observed = mutable.Queue.empty[AhbTxn]
  private var running = true

  // Address and direction of the accepted transfer whose data phase is
  // in progress.
  private var dataPhase: Option[(BigInt, Boolean)] = None

  // A forked thread starts running at once, before the driver's pokes for the
  // current cycle. Sampling begins on the next cycle, where the Monitor region
  // runs after every poke, and the constructor steps to that cycle so no
  // transfer starts unobserved.
  private val thread =
    fork.withRegion(Monitor) {
      while (running) {
        clock.step()
        sample()
      }
    }
  clock.step()

  private def sample(): Unit = {
    if (bus.hreadyout.peek().litToBoolean) {
      // The current data phase completes at this clock edge.
      dataPhase.foreach { case (address, write) =>
        observed.enqueue(
          AhbTxn(
            address = address,
            write = write,
            data =
              if (write)
                bus.hwdata.peek().litValue
              else
                bus.hrdata.peek().litValue,
            error = bus.hresp.peek().litToBoolean
          )
        )
      }

      // A NONSEQ or SEQ address is accepted at the same edge.
      dataPhase =
        if (bus.htrans.peek().litValue >= 2)
          Some((bus.haddr.peek().litValue, bus.hwrite.peek().litToBoolean))
        else
          None
    }
  }

  /** Remove and return the beats completed since the last call. */
  def drain(): Seq[AhbTxn] = {
    val beats = observed.toSeq
    observed.clear()
    beats
  }

  /** Stop sampling. This advances the clock by one cycle. */
  def stop(): Unit =
    if (running) {
      running = false
      thread.joinAndStep(clock)
    }
}
