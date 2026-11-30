// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._
import chiseltest._
import firrtl2.options.TargetDirAnnotation
import org.scalatest.flatspec.AnyFlatSpec

/** Checks driver traffic against the reference model through the scoreboard,
  * using the shared responder as the hardware under test.
  *
  * Tests use a bus monitor unless stated otherwise, so the model is compared
  * with what the bus carried and the driver's responses are compared with the
  * bus.
  */
class AhbMasterBfmCheckerTest extends AnyFlatSpec
    with ChiselScalatestTester {

  private val randomOperations = 200

  private def annotations(dir: String) =
    Seq(
      VerilatorBackendAnnotation,
      WriteVcdAnnotation,
      TargetDirAnnotation(s"modules/ahbmasterbfm/generated/checker/$dir")
    )

  private def startChecker(
      dut: AhbMasterBfmResponder,
      p: AhbMasterBfmDriverParams,
      model: AhbMasterBfmReferenceModel,
      monitored: Boolean = true
    ): AhbMasterBfmChecker = {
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
      if (monitored)
        Some(new AhbMasterBfmMonitor(bus = dut.io.bus, clock = dut.clock))
      else
        None

    new AhbMasterBfmChecker(
      driver = driver,
      p = p,
      model = model,
      monitor = monitor
    )
  }

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    val stride = p.dataWidth / 8
    val mask = (BigInt(1) << p.dataWidth) - 1

    def addr(word: Int): BigInt = BigInt(word * stride)
    def value(n: Int): BigInt = BigInt(0x11 * n) & mask

    for (waits <- Seq(0, 2)) {
      behavior of s"AHB checker ($configName, waits=$waits)"

      it should "match the model for SINGLE, INCR4, and unmapped traffic" in {
        test(new AhbMasterBfmResponder(p = p, waitCycles = waits))
          .withAnnotations(annotations(s"$configName/waits_$waits")) { dut =>
            val checker =
              startChecker(
                dut = dut,
                p = p,
                model = new AhbMasterBfmReferenceModel(p)
              )

            checker.read(addr(3))
            checker.write(address = addr(3), data = value(1))
            checker.read(addr(3))

            checker.writeIncr4(address = addr(4), data = (1 to 4).map(value))
            checker.readIncr4(addr(4))

            // Word 16 is past the last storage location.
            checker.read(addr(16))
            checker.write(address = addr(16), data = value(2))

            // Beats at words 14 and 15 succeed; word 16 answers ERROR.
            checker.writeIncr4(address = addr(14), data = (5 to 8).map(value))
            checker.readIncr4(addr(12))

            checker.finish()
            assert(checker.scoreboard.matched == 20)
            assert(checker.reports.matched == 20)
          }
      }
    }

    behavior of s"AHB checker without a monitor ($configName)"

    it should "match the model using driver responses only" in {
      test(new AhbMasterBfmResponder(p = p))
        .withAnnotations(annotations(s"$configName/responses")) { dut =>
          val checker = startChecker(
            dut = dut,
            p = p,
            model = new AhbMasterBfmReferenceModel(p),
            monitored = false
          )

          checker.write(address = addr(1), data = value(1))
          checker.read(addr(1))
          checker.writeIncr4(address = addr(14), data = (1 to 4).map(value))
          checker.readIncr4(addr(12))

          checker.finish()
          assert(checker.scoreboard.matched == 9)
          assert(checker.reports.matched == 0)
        }
    }

    behavior of s"AHB checker with errorIndex ($configName)"

    it should "match the model when one word always answers ERROR" in {
      test(new AhbMasterBfmResponder(p = p, waitCycles = 2, errorIndex = 1))
        .withAnnotations(annotations(s"$configName/error")) { dut =>
          val checker = startChecker(
            dut = dut,
            p = p,
            model = new AhbMasterBfmReferenceModel(p = p, errorIndex = 1)
          )

          // Stops at beat 1; beats 2 and 3 are never issued.
          checker.writeIncr4(address = addr(0), data = (1 to 4).map(value))
          checker.read(addr(0))
          checker.read(addr(1))
          checker.read(addr(2))

          checker.writeIncr4(address = addr(2), data = (5 to 8).map(value))
          checker.readIncr4(addr(0))
          checker.readIncr4(addr(2))

          checker.finish()
        }
    }

    behavior of s"AHB checker mismatch reporting ($configName)"

    it should "fail when the model disagrees with the responder" in {
      test(new AhbMasterBfmResponder(p = p))
        .withAnnotations(annotations(s"$configName/mismatch")) { dut =>
          // The model wrongly believes word 2 answers ERROR.
          val checker = startChecker(
            dut = dut,
            p = p,
            model = new AhbMasterBfmReferenceModel(p = p, errorIndex = 2)
          )

          checker.write(address = addr(2), data = value(1))
          checker.read(addr(2))

          val message = intercept[AssertionError](checker.finish()).getMessage
          assert(message.contains(
            s"write 0x${addr(2).toString(16)}: expected ERROR, got OKAY"
          ))
          assert(checker.scoreboard.mismatches.length == 2)
        }
    }

    // Each seed fixes the operation sequence, so a failure is reproducible
    // from the test name alone.
    for (seed <- Seq(1, 2, 3)) {
      val waits = seed % 3
      val errorIndex =
        if (seed == 3)
          5
        else
          -1

      behavior of
        s"AHB checker random traffic ($configName, seed=$seed, waits=$waits, " +
        s"errorIndex=$errorIndex)"

      it should s"match the model for $randomOperations random operations" in {
        test(
          new AhbMasterBfmResponder(
            p = p,
            waitCycles = waits,
            errorIndex = errorIndex
          )
        ).withAnnotations(annotations(s"$configName/random_$seed")) { dut =>
          val checker = startChecker(
            dut = dut,
            p = p,
            model =
              new AhbMasterBfmReferenceModel(p = p, errorIndex = errorIndex)
          )
          val rng = new scala.util.Random(seed)

          // Words 16 to 19 are unmapped, and bursts starting at words 13 to
          // 19 run past the last storage location, so errors occur naturally.
          def randomWord(): Int = rng.nextInt(20)
          def randomData(): BigInt = BigInt(p.dataWidth, rng)

          for (_ <- 0 until randomOperations) {
            rng.nextInt(4) match {
              case 0 =>
                checker.write(address = addr(randomWord()), data = randomData())
              case 1 => checker.read(addr(randomWord()))
              case 2 =>
                checker.writeIncr4(
                  address = addr(randomWord()),
                  data = Seq.fill(4)(randomData())
                )
              case _ => checker.readIncr4(addr(randomWord()))
            }
          }

          // Read every word back so the final storage is compared too.
          for (word <- 0 until 16) {
            checker.read(addr(word))
          }

          checker.finish()
          assert(checker.scoreboard.matched > randomOperations)
        }
      }
    }
  }
}
