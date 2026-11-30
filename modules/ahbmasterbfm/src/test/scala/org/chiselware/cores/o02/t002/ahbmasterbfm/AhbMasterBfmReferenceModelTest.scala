// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import org.scalatest.flatspec.AnyFlatSpec

/** Software-only checks of the reference model. No hardware is simulated. */
class AhbMasterBfmReferenceModelTest extends AnyFlatSpec {

  behavior of "AHB reference model construction"

  it should "reject an errorIndex outside the storage" in {
    val p = AhbMasterBfmDriverParams()
    for (index <- Seq(-2, 16)) {
      assertThrows[IllegalArgumentException] {
        new AhbMasterBfmReferenceModel(p = p, errorIndex = index)
      }
    }
  }

  for ((configName, p) <- AhbMasterBfmDriverParams.simConfigMap) {
    val stride = p.dataWidth / 8
    val mask = (BigInt(1) << p.dataWidth) - 1

    behavior of s"AHB reference model SINGLE ($configName)"

    it should "return written data and zero for unwritten words" in {
      val model = new AhbMasterBfmReferenceModel(p)
      val value = BigInt("a5a5a5a5", 16) & mask

      assert(
        model.predictSingle(
          address = BigInt(stride),
          write = true,
          data = value
        ) ==
          AhbTxn(
            address = BigInt(stride),
            write = true,
            data = value,
            error = false
          )
      )
      assert(
        model.predictSingle(address = BigInt(stride), write = false) ==
          AhbTxn(
            address = BigInt(stride),
            write = false,
            data = value,
            error = false
          )
      )
      assert(model.predictSingle(address = BigInt(0), write = false).data ==
        BigInt(0))
    }

    it should "predict ERROR past the last word without changing storage" in {
      val model = new AhbMasterBfmReferenceModel(p)
      val outside = BigInt(16 * stride)

      assert(model.predictSingle(
        address = outside,
        write = true,
        data = BigInt(1)
      ).error)

      val read = model.predictSingle(address = outside, write = false)
      assert(read.error)
      assert(read.data == BigInt(0))
    }

    it should "predict ERROR at errorIndex and leave that word unwritten" in {
      val model = new AhbMasterBfmReferenceModel(p = p, errorIndex = 2)

      assert(model.predictSingle(
        address = BigInt(2 * stride),
        write = true,
        data = BigInt(7)
      ).error)
      assert(model.stored(BigInt(2 * stride)) == BigInt(0))
      assert(!model.predictSingle(
        address = BigInt(stride),
        write = true,
        data = BigInt(7)
      ).error)
    }

    it should "reject a misaligned address" in {
      if (stride > 1) {
        val model = new AhbMasterBfmReferenceModel(p)
        assertThrows[IllegalArgumentException] {
          model.predictSingle(address = BigInt(1), write = false)
        }
      }
    }

    behavior of s"AHB reference model INCR4 ($configName)"

    it should "predict four incrementing beats and store each value" in {
      val model = new AhbMasterBfmReferenceModel(p)
      val values = Seq(1, 2, 3, 4).map(BigInt(_))

      val written = model.predictIncr4(
        address = BigInt(0),
        write = true,
        data = values
      )
      assert(written.map(_.address) ==
        Vector(0, 1, 2, 3).map(i => BigInt(i * stride)))
      assert(written.forall(!_.error))

      val read = model.predictIncr4(address = BigInt(0), write = false)
      assert(read.map(_.data) == values.toVector)
    }

    it should "stop after the errored beat and skip the remaining beats" in {
      for (errorBeat <- 0 until 4) {
        val model =
          new AhbMasterBfmReferenceModel(p = p, errorIndex = errorBeat)
        val values = Seq(1, 2, 3, 4).map(BigInt(_))

        val result = model.predictIncr4(
          address = BigInt(0),
          write = true,
          data = values
        )
        assert(result.length == errorBeat + 1)
        assert(result.init.forall(!_.error))
        assert(result.last.error)

        for (beat <- 0 until 4) {
          val expected =
            if (beat < errorBeat)
              values(beat)
            else
              BigInt(0)
          assert(model.stored(BigInt(beat * stride)) == expected)
        }
      }
    }

    it should "stop at the first beat past the last word" in {
      val model = new AhbMasterBfmReferenceModel(p)
      val result = model.predictIncr4(
        address = BigInt(14 * stride),
        write = false
      )

      assert(result.map(_.error) == Vector(false, false, true))
    }

    it should "reject a burst without exactly four values" in {
      val model = new AhbMasterBfmReferenceModel(p)
      assertThrows[IllegalArgumentException] {
        model.predictIncr4(
          address = BigInt(0),
          write = true,
          data = Seq(BigInt(1))
        )
      }
    }
  }
}
