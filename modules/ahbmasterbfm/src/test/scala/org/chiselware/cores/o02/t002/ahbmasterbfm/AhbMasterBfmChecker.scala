// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chiseltest._

import scala.util.Try

/** Runs driver operations through the reference model and scoreboards.
  *
  * Each call issues the operation with the driver, asks the model what should
  * have happened, and compares the two. The driver runs first so that a request
  * it rejects before touching the bus leaves no prediction behind.
  *
  * With a monitor, the beats the monitor saw on the bus are compared with the
  * model, and the driver's reported responses are compared with the bus in a
  * second scoreboard. Without a monitor, the driver's responses are compared
  * with the model; their addresses and write data then come from the request,
  * so only the error status and read data are observed.
  *
  * Every operation is complete when its driver call returns, so each one ends
  * the scoreboard operation. A burst that returns too few beats is reported
  * once instead of shifting every later comparison.
  *
  * Create the checker, and its monitor, from the test's main thread and issue
  * every bus operation through the checker. With a monitor, each operation runs
  * in a short-lived forked thread, because ChiselTest does not let a forked
  * thread such as the monitor peek signals that its parent thread pokes after
  * creating it.
  */
class AhbMasterBfmChecker(
    driver: AhbMasterBfmBurstDriver,
    p: AhbMasterBfmDriverParams,
    model: AhbMasterBfmReferenceModel,
    monitor: Option[AhbMasterBfmMonitor] = None) {

  private val stride = p.dataWidth / 8

  /** Compares the model's predictions with the observed beats. */
  val scoreboard =
    new AhbMasterBfmScoreboard(name =
      if (monitor.isDefined)
        "Model vs bus"
      else
        "Model vs driver responses"
    )

  /** Compares the driver's reported responses with the bus. */
  val reports = new AhbMasterBfmScoreboard(name = "Bus vs driver responses")

  def write(
      address: BigInt,
      data: BigInt
    ): AhbMasterBfmResponse = {
    val response = drive(driver.write(address = address, data = data))
    check(
      predicted = Seq(model.predictSingle(
        address = address,
        write = true,
        data = data
      )),
      reported = Seq(AhbTxn(
        address = address,
        write = true,
        data = data,
        error = response.error
      ))
    )
    response
  }

  def read(address: BigInt): AhbMasterBfmResponse = {
    val response = drive(driver.read(address = address))
    check(
      predicted = Seq(model.predictSingle(address = address, write = false)),
      reported = Seq(AhbTxn(
        address = address,
        write = false,
        data = response.data,
        error = response.error
      ))
    )
    response
  }

  def writeIncr4(
      address: BigInt,
      data: Seq[BigInt]
    ): Vector[AhbMasterBfmResponse] = {
    val responses = drive(driver.writeIncr4(address = address, data = data))
    check(
      predicted =
        model.predictIncr4(address = address, write = true, data = data),
      reported = beats(
        address = address,
        write = true,
        data = data,
        responses = responses
      )
    )
    responses
  }

  def readIncr4(address: BigInt): Vector[AhbMasterBfmResponse] = {
    val responses = drive(driver.readIncr4(address = address))
    check(
      predicted = model.predictIncr4(address = address, write = false),
      reported = beats(
        address = address,
        write = false,
        data = Seq.fill(4)(BigInt(0)),
        responses = responses
      )
    )
    responses
  }

  /** Stop the monitor, then fail with every mismatch from both scoreboards. */
  def finish(): Unit = {
    monitor.foreach { m =>
      m.stop()
      // Any beat seen after the last operation was never requested.
      scoreboard.observeAll(m.drain())
    }

    val failures = Seq(scoreboard, reports).flatMap(board =>
      Try(board.finish()).failed.toOption.map(_.getMessage)
    )
    if (failures.nonEmpty) {
      throw new AssertionError(failures.mkString("\n"))
    }
  }

  private def drive[T](operation: => T): T =
    if (monitor.isDefined) {
      var result: Option[T] = None
      fork {
        result = Some(operation)
      }.join()
      result.get
    } else {
      operation
    }

  private def check(
      predicted: Seq[AhbTxn],
      reported: Seq[AhbTxn]
    ): Unit = {
    val observed = monitor.map(_.drain()).getOrElse(reported)

    scoreboard.expectAll(predicted)
    scoreboard.observeAll(observed)
    scoreboard.endOperation()

    if (monitor.isDefined) {
      reports.expectAll(observed)
      reports.observeAll(reported)
      reports.endOperation()
    }
  }

  private def beats(
      address: BigInt,
      write: Boolean,
      data: Seq[BigInt],
      responses: Seq[AhbMasterBfmResponse]
    ): Seq[AhbTxn] =
    responses.zipWithIndex.map { case (response, beat) =>
      AhbTxn(
        address = address + BigInt(beat * stride),
        write = write,
        data =
          if (write)
            data(beat)
          else
            response.data,
        error = response.error
      )
    }
}
