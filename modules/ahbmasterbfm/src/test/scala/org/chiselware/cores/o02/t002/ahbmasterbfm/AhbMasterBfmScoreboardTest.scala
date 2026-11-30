// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import org.scalatest.flatspec.AnyFlatSpec

/** Software-only checks of the scoreboard. No hardware is simulated. */
class AhbMasterBfmScoreboardTest extends AnyFlatSpec {

  private def write(
      address: Int,
      data: Int,
      error: Boolean = false
    ) =
    AhbTxn(
      address = BigInt(address),
      write = true,
      data = BigInt(data),
      error = error
    )

  private def read(
      address: Int,
      data: Int,
      error: Boolean = false
    ) =
    AhbTxn(
      address = BigInt(address),
      write = false,
      data = BigInt(data),
      error = error
    )

  private def failure(scoreboard: AhbMasterBfmScoreboard): String =
    intercept[AssertionError](scoreboard.finish()).getMessage

  behavior of "AHB scoreboard"

  it should "pass when every observed beat matches its prediction" in {
    val scoreboard = new AhbMasterBfmScoreboard
    val beats = Seq(
      write(address = 0x0, data = 0x11),
      read(address = 0x0, data = 0x11),
      read(address = 0x40, data = 0, error = true)
    )

    scoreboard.expectAll(beats)
    scoreboard.observeAll(beats)

    scoreboard.finish()
    assert(scoreboard.matched == 3)
    assert(scoreboard.mismatches.isEmpty)
  }

  it should "report wrong read data with the expected and actual values" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expect(read(address = 0x8, data = 0x33))
    scoreboard.observe(read(address = 0x8, data = 0x44))

    assert(
      failure(scoreboard).contains("read 0x8: expected data 0x33, got 0x44")
    )
  }

  it should "report a wrong error status" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expect(write(address = 0x4, data = 0x22, error = true))
    scoreboard.observe(write(address = 0x4, data = 0x22))

    assert(failure(scoreboard).contains("write 0x4: expected ERROR, got OKAY"))
  }

  it should "report a wrong address or direction" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expect(write(address = 0x4, data = 0x22))
    scoreboard.observe(read(address = 0x8, data = 0x22))

    val message = failure(scoreboard)
    assert(message.contains("expected address 0x4, got 0x8"))
    assert(message.contains("expected write, got read"))
  }

  it should "report predictions that were never observed" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expectAll(Seq(
      write(address = 0x0, data = 0x11),
      write(address = 0x4, data = 0x22)
    ))
    scoreboard.observe(write(address = 0x0, data = 0x11))

    assert(scoreboard.outstanding == Seq(write(address = 0x4, data = 0x22)))
    assert(failure(scoreboard).contains("missing write 0x4 data 0x22 OKAY"))
  }

  it should "report observed beats that were never predicted" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.observe(read(address = 0xc, data = 0x44))

    assert(failure(scoreboard).contains("unexpected read 0xc data 0x44 OKAY"))
  }

  it should "ignore read data on ERROR" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expect(read(address = 0x40, data = 0, error = true))
    scoreboard.observe(read(address = 0x40, data = 0x5a, error = true))

    scoreboard.finish()
  }

  it should "compare write data" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expect(write(address = 0x0, data = 0x11))
    scoreboard.observe(write(address = 0x0, data = 0x22))

    assert(
      failure(scoreboard).contains("write 0x0: expected data 0x11, got 0x22")
    )
  }

  it should "collect every mismatch instead of stopping at the first" in {
    val scoreboard = new AhbMasterBfmScoreboard
    scoreboard.expectAll(Seq(
      read(address = 0x0, data = 1),
      read(address = 0x4, data = 2),
      read(address = 0x8, data = 3)
    ))
    scoreboard.observeAll(Seq(
      read(address = 0x0, data = 9),
      read(address = 0x4, data = 2),
      read(address = 0x8, data = 9)
    ))

    assert(scoreboard.matched == 1)
    assert(scoreboard.mismatches.length == 2)
    assert(failure(
      scoreboard
    ).contains("1 matched, 2 mismatched or unexpected, 0 missing"))
  }

  it should "report a short burst once instead of shifting later beats" in {
    val scoreboard = new AhbMasterBfmScoreboard

    // A four-beat burst that returned only three beats.
    scoreboard.expectAll(Seq(0x0, 0x4, 0x8, 0xc).map(a =>
      write(address = a, data = 1)
    ))
    scoreboard.observeAll(Seq(0x0, 0x4, 0x8).map(a =>
      write(address = a, data = 1)
    ))
    scoreboard.endOperation()

    // The next operation still lines up with its own prediction.
    scoreboard.expect(read(address = 0x0, data = 1))
    scoreboard.observe(read(address = 0x0, data = 1))

    assert(scoreboard.matched == 4)
    assert(scoreboard.mismatches ==
      Seq("missing write 0xc data 0x1 OKAY: never observed"))
    assert(failure(
      scoreboard
    ).contains("4 matched, 0 mismatched or unexpected, 1 missing"))
  }

  behavior of "AHB scoreboard with the reference model"

  it should "accept an INCR4 that stops at the errorIndex beat" in {
    val p = AhbMasterBfmDriverParams()
    val model = new AhbMasterBfmReferenceModel(p = p, errorIndex = 1)
    val scoreboard = new AhbMasterBfmScoreboard

    scoreboard.expectAll(
      model.predictIncr4(
        address = BigInt(0),
        write = true,
        data = Seq(1, 2, 3, 4).map(BigInt(_))
      )
    )
    scoreboard.observeAll(Seq(
      write(address = 0x0, data = 1),
      write(address = 0x4, data = 2, error = true)
    ))

    scoreboard.finish()
  }

  it should "catch read-back data shifted by one beat" in {
    val p = AhbMasterBfmDriverParams()
    val model = new AhbMasterBfmReferenceModel(p)
    val scoreboard = new AhbMasterBfmScoreboard
    val values = Seq(0x11, 0x22, 0x33, 0x44).map(BigInt(_))

    model.predictIncr4(address = BigInt(0), write = true, data = values)
    scoreboard.expectAll(model.predictIncr4(address = BigInt(0), write = false))
    scoreboard.observeAll(
      Seq(
        read(address = 0x0, data = 0x22),
        read(address = 0x4, data = 0x33),
        read(address = 0x8, data = 0x44),
        read(address = 0xc, data = 0x00)
      )
    )

    assert(scoreboard.mismatches.length == 4)
    assert(
      failure(scoreboard).contains("read 0x0: expected data 0x11, got 0x22")
    )
  }
}
