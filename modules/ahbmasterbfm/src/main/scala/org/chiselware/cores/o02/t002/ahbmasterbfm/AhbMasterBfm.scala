// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import _root_.circt.stage.ChiselStage
import chisel3._
import org.chiselware.ipf.{ IpfJsonFile, ParamCli }
import org.chiselware.syn.{ RunScriptFile, StaTclFile, YosysTclFile }

object AhbMasterBfm {
  def apply(params: AhbMasterBfmParams)
      : AhbMasterBfm = Module(new AhbMasterBfm(params))
}

/** A D-Flip-Flop with asynchronous reset
  *
  * <img src="AhbMasterBfm-blockdiagram.png" />
  *
  * @constructor
  *   create a new AhbMasterBfm
  * @param width
  *   defines the data width of the AhbMasterBfm
  * @author
  *   Warren Savage
  * @todo
  *
  * @see
  *   [[http://www.yourcompany.com]] for more information.
  */

class AhbMasterBfm(p: AhbMasterBfmParams) extends Module {
  val io = IO(new Bundle {
    val d = Input(UInt(p.width.W))
    val q = Output(UInt(p.width.W))
    val enable = Input(Bool())
  })

  val q = RegInit(0.U(p.width.W))

  when(io.enable) {
    q := io.d
  }

  io.q := q
}

/** Generate Verilog and related collateral for each configuration to be used as
  * part of the regression framework.
  */
object Main extends App {
  val coreDir = s"modules/${AhbMasterBfmParams.MainClassName.toLowerCase()}"

  AhbMasterBfmParams.synConfigMap.foreach { case (configName, configParams) =>
    val myOpts = Array(
      "--lowering-options=disallowLocalVariables,disallowPackedArrays",
      "--disable-all-randomization",
      "--strip-debug-info",
      "--split-verilog",
      s"-o=${coreDir}/generated/synTestCases/$configName"
    )
    println()
    println(s"Generating Verilog for config: $configName")
    ChiselStage.emitSystemVerilog(
      gen = new AhbMasterBfm(p = configParams),
      firtoolOpts = myOpts
    )

    // Generate synthesis files and scripts
    SdcFile.create(
      p = configParams,
      sdcFilePath = s"${coreDir}/generated/synTestCases/$configName"
    )
    YosysTclFile.create(
      mainClassName = AhbMasterBfmParams.MainClassName,
      synTestDir = s"${coreDir}/generated/synTestCases/$configName"
    )
    StaTclFile.create(
      mainClassName = AhbMasterBfmParams.MainClassName,
      synTestDir = s"${coreDir}/generated/synTestCases/$configName"
    )
    RunScriptFile.create(
      mainClassName = AhbMasterBfmParams.MainClassName,
      configs = AhbMasterBfmParams.synConfigs,
      runDir = s"${coreDir}/generated/synTestCases"
    )
  }
}

/** Generate artifacts for the IP Factory to download upon a user request.
  * ```
  * This includes
  * - A single Verilog configuration consisting of a filelist.f & Verilog files
  * - An sdc file
  * - The core's User Guide (in PDF)
  * - A JSON file
  *
  * This is executed by the following SBT command line:
  *
  * sbt "project core" "runMain org.chiselware.cores.o02.t002.ahbmasterbfm.GenVerWithParamCli -- --params='(width=8)'"
  * ```
  */
object GenVerWithParamCli extends App {
  val p = ParamCli.parseParams(args)
  val params = AhbMasterBfmParams.fromMap(p)

  ChiselStage.emitSystemVerilog(
    new AhbMasterBfm(params),
    firtoolOpts = Array(
      "--lowering-options=disallowLocalVariables,disallowPackedArrays",
      "--disable-all-randomization",
      "--strip-debug-info",
      "--split-verilog",
      s"-o=.ipf"
    )
  )

  SdcFile.create(
    p = params,
    sdcFilePath = ".ipf"
  )

  IpfJsonFile.create(
    p = IpfParamsMap.params,
    jsonFilePath = s".ipf/${AhbMasterBfmParams.MainClassName}.json"
  )

}
