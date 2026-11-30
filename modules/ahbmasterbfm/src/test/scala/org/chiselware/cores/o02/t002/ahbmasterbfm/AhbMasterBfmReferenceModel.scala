// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import scala.collection.mutable

/** One completed AHB beat, as predicted or observed.
  *
  * For a write, data is the value written. For a read, data is the value
  * returned, and is only meaningful when error is false.
  */
case class AhbTxn(
    address: BigInt,
    write: Boolean,
    data: BigInt,
    error: Boolean)

/** Transaction-level model of AhbMasterBfmResponder.
  *
  * Predicts the result of each SINGLE or INCR4 operation without simulating
  * clocks or pipelining. Its rules must match the responder: words beyond the
  * last storage location, and the optional errorIndex word, answer ERROR;
  * errored beats never change storage; an INCR4 stops after its first errored
  * beat, as the burst driver does.
  *
  * @param words
  *   Number of full-width storage locations in the modeled responder.
  * @param errorIndex
  *   Storage index that always returns ERROR, or -1 for none.
  */
class AhbMasterBfmReferenceModel(
    p: AhbMasterBfmDriverParams,
    words: Int = 16,
    errorIndex: Int = -1) {

  require(words >= 1, "words must be positive")
  require(
    errorIndex >= -1 && errorIndex < words,
    "errorIndex must be -1 or a storage index"
  )

  private val stride = p.dataWidth / 8
  private val memory = mutable.Map.empty[BigInt, BigInt]

  private def indexOf(address: BigInt): BigInt = {
    require(
      address >= 0 && address % stride == 0,
      "address must be aligned to the full transfer width"
    )
    address / stride
  }

  private def isError(index: BigInt): Boolean =
    index >= words || index == BigInt(errorIndex)

  /** Stored value at a byte address. Words never written read as zero. */
  def stored(address: BigInt): BigInt =
    memory.getOrElse(indexOf(address), BigInt(0))

  /** Predict one SINGLE transfer and apply it to the modeled storage. */
  def predictSingle(
      address: BigInt,
      write: Boolean,
      data: BigInt = BigInt(0)
    ): AhbTxn = {
    val index = indexOf(address)
    val error = isError(index)

    if (write && !error) {
      memory(index) = data
    }

    val result =
      if (write)
        data
      else if (error)
        BigInt(0)
      else
        memory.getOrElse(index, BigInt(0))

    AhbTxn(address = address, write = write, data = result, error = error)
  }

  /** Predict one INCR4 burst, beat by beat.
    *
    * The result ends with the first errored beat, because the driver cancels
    * the remaining beats after an ERROR response.
    */
  def predictIncr4(
      address: BigInt,
      write: Boolean,
      data: Seq[BigInt] = Seq.fill(4)(BigInt(0))
    ): Vector[AhbTxn] = {
    require(data.length == 4, "INCR4 requires exactly four beats")

    val beats = Vector.newBuilder[AhbTxn]
    var beat = 0
    var failed = false

    while (beat < 4 && !failed) {
      val result = predictSingle(
        address = address + BigInt(beat * stride),
        write = write,
        data = data(beat)
      )
      beats += result
      failed = result.error
      beat += 1
    }

    beats.result()
  }
}
