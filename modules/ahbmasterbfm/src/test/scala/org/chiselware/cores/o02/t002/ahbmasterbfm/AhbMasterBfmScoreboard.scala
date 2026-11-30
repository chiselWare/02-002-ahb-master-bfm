// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import scala.collection.mutable

/** In-order scoreboard comparing predicted and observed AHB beats.
  *
  * Predictions are queued with expect. Each observed beat is compared with the
  * oldest queued prediction. Every mismatch is recorded instead of stopping at
  * the first, and finish fails with the complete list.
  *
  * Address, direction, and error status must always match. Data must match for
  * writes and for successful reads; read data is ignored on ERROR because it is
  * not meaningful.
  *
  * @param name
  *   Label at the start of the failure report.
  */
class AhbMasterBfmScoreboard(name: String = "Scoreboard") {

  private val pending = mutable.Queue.empty[AhbTxn]
  private val problems = mutable.ArrayBuffer.empty[String]
  private var matchedBeats = 0
  private var wrongBeats = 0
  private var missingBeats = 0

  /** Queue one predicted beat. */
  def expect(predicted: AhbTxn): Unit =
    pending.enqueue(predicted)

  /** Queue predicted beats in order, such as one INCR4 burst. */
  def expectAll(predicted: Seq[AhbTxn]): Unit =
    predicted.foreach(expect)

  /** Compare one observed beat with the oldest queued prediction. */
  def observe(actual: AhbTxn): Unit = {
    if (pending.isEmpty) {
      wrongBeats += 1
      problems += s"unexpected ${describe(actual)}: nothing was expected"
    } else {
      val predicted = pending.dequeue()
      val differing = differences(predicted = predicted, actual = actual)
      if (differing.isEmpty) {
        matchedBeats += 1
      } else {
        wrongBeats += 1
        problems += s"${label(predicted)}: ${differing.mkString(", ")}"
      }
    }
  }

  /** Observe beats in order, such as the responses of one INCR4 burst. */
  def observeAll(actual: Seq[AhbTxn]): Unit =
    actual.foreach(observe)

  /** Mark the end of one complete operation.
    *
    * Predictions still queued here were never observed. They are reported as
    * missing now, so later operations are not compared against them.
    */
  def endOperation(): Unit =
    while (pending.nonEmpty) {
      missingBeats += 1
      problems += s"missing ${describe(pending.dequeue())}: never observed"
    }

  def matched: Int = matchedBeats
  def mismatches: Seq[String] = problems.toSeq
  def outstanding: Seq[AhbTxn] = pending.toSeq

  /** Fail if any beat mismatched, arrived unexpectedly, or never arrived. */
  def finish(): Unit = {
    endOperation()

    if (problems.nonEmpty) {
      val summary =
        s"$name: $matchedBeats matched, $wrongBeats mismatched " +
          s"or unexpected, $missingBeats missing"
      throw new AssertionError((summary +: problems.toSeq).mkString("\n  "))
    }
  }

  private def differences(
      predicted: AhbTxn,
      actual: AhbTxn
    ): Seq[String] = {
    val problems = mutable.ArrayBuffer.empty[String]

    if (predicted.address != actual.address) {
      problems +=
        s"expected address ${hex(predicted.address)}, got ${hex(actual.address)}"
    }
    if (predicted.write != actual.write) {
      problems += s"expected ${direction(predicted)}, got ${direction(actual)}"
    }
    if (predicted.error != actual.error) {
      problems += s"expected ${status(predicted)}, got ${status(actual)}"
    }

    val dataMatters = predicted.write || (!predicted.error && !actual.error)
    if (dataMatters && predicted.data != actual.data) {
      problems +=
        s"expected data ${hex(predicted.data)}, got ${hex(actual.data)}"
    }

    problems.toSeq
  }

  private def hex(value: BigInt): String = s"0x${value.toString(16)}"
  private def direction(t: AhbTxn): String =
    if (t.write)
      "write"
    else
      "read"
  private def status(t: AhbTxn): String =
    if (t.error)
      "ERROR"
    else
      "OKAY"
  private def label(t: AhbTxn): String = s"${direction(t)} ${hex(t.address)}"

  private def describe(t: AhbTxn): String =
    s"${label(t)} data ${hex(t.data)} ${status(t)}"
}
