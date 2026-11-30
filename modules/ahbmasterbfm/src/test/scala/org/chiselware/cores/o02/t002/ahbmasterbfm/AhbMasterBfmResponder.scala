// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._

/** Shared test-only responder with sixteen full-width storage locations.
  *
  * This is a driver test fixture, not the crossbar implementation. It accepts
  * pipelined SINGLE and INCR4 transfers. Invalid requests, and an optional
  * storage index, produce a two-cycle ERROR response after any configured wait
  * states. Accepted addresses are counted to detect unwanted transfers after
  * burst cancellation.
  *
  * Assertions check burst sequencing and that master signals stay stable during
  * normal wait states.
  *
  * @param waitCycles
  *   Wait states inserted in every data phase, from 0 through 100.
  * @param errorIndex
  *   Storage index that always returns ERROR, or -1 for none.
  */
class AhbMasterBfmResponder(
    p: AhbMasterBfmDriverParams,
    waitCycles: Int = 0,
    errorIndex: Int = -1)
    extends Module {

  require(waitCycles >= 0 && waitCycles <= 100)
  require(errorIndex >= -1 && errorIndex < 16)

  val io = IO(new Bundle {
    val bus = Flipped(new AhbMasterBfmPort(p))
    val accepted = Output(UInt(32.W))
  })

  private val stride = p.dataWidth / 8
  private val size = Integer.numberOfTrailingZeros(stride)
  private val memory = RegInit(
    VecInit(Seq.fill(16)(0.U(p.dataWidth.W)))
  )

  private val active = RegInit(false.B)
  private val remaining = RegInit(0.U(8.W))
  private val savedIndex = RegInit(0.U(4.W))
  private val savedWrite = RegInit(false.B)
  private val savedError = RegInit(false.B)
  private val accepted = RegInit(0.U(32.W))

  private val burstRemaining = RegInit(0.U(3.W))
  private val lastAddress = RegInit(0.U(p.addrWidth.W))

  private val wordAddress = io.bus.haddr >> size
  private val selectedError =
    if (errorIndex < 0)
      false.B
    else
      wordAddress === errorIndex.U

  private val valid =
    wordAddress < 16.U &&
      (io.bus.haddr % stride.U) === 0.U &&
      io.bus.hsize === size.U &&
      (io.bus.hburst === 0.U || io.bus.hburst === 3.U)

  private val requestError = !valid || selectedError

  io.accepted := accepted
  io.bus.hreadyout := !active || remaining === 0.U
  io.bus.hresp := active && savedError && remaining <= 1.U
  io.bus.hrdata := Mux(
    active && !savedError,
    memory(savedIndex),
    0.U
  )

  // Complete the current data phase.
  when(active) {
    when(remaining =/= 0.U) {
      remaining := remaining - 1.U
    }.otherwise {
      when(savedWrite && !savedError) {
        memory(savedIndex) := io.bus.hwdata
      }
      active := false.B
    }
  }

  when(io.bus.hresp) {
    burstRemaining := 0.U
  }

  // Accept the next address, potentially on the same edge that
  // completes the preceding data phase.
  when(io.bus.hreadyout && io.bus.htrans(1)) {
    when(io.bus.hburst === 3.U) {
      when(io.bus.htrans === 2.U) {
        assert(burstRemaining === 0.U, "previous burst was not completed")
        burstRemaining := 3.U
      }.otherwise {
        assert(burstRemaining =/= 0.U, "SEQ without an active INCR4 burst")
        assert(
          io.bus.haddr === lastAddress + stride.U,
          "burst address did not increment by the transfer size"
        )
        burstRemaining := burstRemaining - 1.U
      }
    }.otherwise {
      assert(io.bus.htrans === 2.U, "SINGLE must start with NONSEQ")
    }

    lastAddress := io.bus.haddr
    accepted := accepted + 1.U
    active := true.B
    savedIndex := wordAddress % 16.U
    savedWrite := io.bus.hwrite
    savedError := requestError
    remaining := Mux(
      requestError,
      (waitCycles + 1).U,
      waitCycles.U
    )
  }

  // Monitor normal wait states, allowing cancellation after ERROR.
  private val historyValid = RegInit(false.B)
  historyValid := true.B

  private val previousStall = RegNext(!io.bus.hreadyout)
  private val previousError = RegNext(io.bus.hresp)
  private val previousActive = RegNext(active)
  private val previousWrite = RegNext(savedWrite)

  private val previousAddress = RegNext(io.bus.haddr)
  private val previousTransfer = RegNext(io.bus.htrans)
  private val previousDirection = RegNext(io.bus.hwrite)
  private val previousSize = RegNext(io.bus.hsize)
  private val previousBurst = RegNext(io.bus.hburst)
  private val previousData = RegNext(io.bus.hwdata)

  when(historyValid && previousStall && !previousError) {
    assert(io.bus.haddr === previousAddress, "address changed during wait")
    assert(
      (
        (io.bus.htrans === previousTransfer) ||
          (
            io.bus.hresp &&
              !io.bus.hreadyout &&
              previousTransfer(1) &&
              io.bus.htrans === 0.U
          )
      ),
      "HTRANS changed during wait without ERROR cancellation"
    )
    assert(io.bus.hwrite === previousDirection, "HWRITE changed during wait")
    assert(io.bus.hsize === previousSize, "HSIZE changed during wait")
    assert(io.bus.hburst === previousBurst, "HBURST changed during wait")
  }

  when(historyValid && previousStall && previousActive && previousWrite) {
    assert(io.bus.hwdata === previousData, "write data changed during wait")
  }
}
