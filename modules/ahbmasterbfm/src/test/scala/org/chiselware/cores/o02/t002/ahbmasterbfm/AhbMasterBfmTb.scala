// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import chisel3._

/** AhbMasterBfmTb is a simple test bench wrapper to hold a single instance of
  * AhbMasterBfm.
  *
  * @param p
  *   A customization of default parameters contained in AhbMasterBfmParams case
  *   class.
  */

class AhbMasterBfmTb(p: AhbMasterBfmParams) extends Module {
  val io = IO(new Bundle {
    val in = Input(UInt(p.width.W))
    val out = Output(UInt(p.width.W))
    val enable = Input(Bool())
  })

  val dut = AhbMasterBfm(p)
  dut.io.d := io.in
  dut.io.enable := io.enable
  io.out := dut.io.q
}
