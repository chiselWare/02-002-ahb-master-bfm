// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

/** Checks the bus monitor's recorded beats against hand-written expectations.
  *
  * The expectations do not use the reference model, so these tests check the
  * monitor on its own.
  */
class AhbMasterBfmMonitorTest extends AnyFlatSpec
    with ChiselScalatestTester {

  private case class Bench(
      driver: AhbMasterBfmBurstDriver,
      monitor: AhbMasterBfmMonitor)

  // Drive the bus from a forked thread; see AhbMasterBfmMonitor.
  private def driving(operations: => Unit): Unit =
    fork {
      operations
    }.join()

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    val stride = p.dataWidth / 8
    val mask = (BigInt(1) << p.dataWidth) - 1

    def addr(word: Int): BigInt = BigInt(word * stride)
    def value(n: Int): BigInt = BigInt(0x11 * n) & mask

    def beat(
        word: Int,
        write: Boolean,
        data: BigInt,
        error: Boolean = false
      ): AhbTxn =
      AhbTxn(address = addr(word), write = write, data = data, error = error)

    def run(
        dir: String,
        responder: => AhbMasterBfmResponder
      )(body: Bench => Unit
      ): Unit =
      test(responder).withAnnotations(
        Seq(
          VerilatorBackendAnnotation,
          TargetDirAnnotation(
            s"modules/ahbmasterbfm/generated/monitor/$configName/$dir"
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

        val monitor =
          new AhbMasterBfmMonitor(bus = dut.io.bus, clock = dut.clock)
        body(Bench(driver = driver, monitor = monitor))
        monitor.stop()
        assert(monitor.drain().isEmpty)
      }

    behavior of s"AHB bus monitor ($configName)"

    it should "record SINGLE beats with bus data through wait states" in {
      run(
        dir = "single",
        responder = new AhbMasterBfmResponder(p = p, waitCycles = 2)
      ) {
        case Bench(driver, monitor) =>
          driving {
            driver.write(address = addr(3), data = value(5))
            driver.read(addr(3))
            driver.read(addr(16))
          }

          assert(monitor.drain() == Seq(
            beat(word = 3, write = true, data = value(5)),
            beat(word = 3, write = false, data = value(5)),
            beat(word = 16, write = false, data = BigInt(0), error = true)
          ))
      }
    }

    it should "record pipelined INCR4 beats and stop at an ERROR" in {
      run(
        dir = "incr4",
        responder =
          new AhbMasterBfmResponder(p = p, waitCycles = 1, errorIndex = 2)
      ) {
        case Bench(driver, monitor) =>
          val values = (1 to 4).map(value)

          driving {
            driver.writeIncr4(address = addr(4), data = values)
            driver.readIncr4(addr(4))
          }
          assert(monitor.drain() ==
            (0 until 4).map(i =>
              beat(word = 4 + i, write = true, data = values(i))
            ) ++
            (0 until 4).map(i =>
              beat(word = 4 + i, write = false, data = values(i))
            ))

          // Word 2 answers ERROR, so the burst ends after its third beat.
          driving(driver.writeIncr4(address = addr(0), data = values))
          assert(monitor.drain() == Seq(
            beat(word = 0, write = true, data = values(0)),
            beat(word = 1, write = true, data = values(1)),
            beat(word = 2, write = true, data = values(2), error = true)
          ))
      }
    }
  }
}
