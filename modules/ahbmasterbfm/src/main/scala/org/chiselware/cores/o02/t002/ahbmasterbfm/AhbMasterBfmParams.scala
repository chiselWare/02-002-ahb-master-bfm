// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import org.chiselware.ipf.{ FieldType, IpfParams }

import java.io.{ File, PrintWriter }
import scala.collection.mutable.LinkedHashMap

/** Default parameter settings for AhbMasterBfm
  *
  * @constructor
  *   default parameter settings
  * @param width
  *   specifies the width of the AhbMasterBfm
  * @author
  *   Warren Savage
  * @see
  *   [[http://www.mycompany.com]] for more information
  */
case class AhbMasterBfmParams(
    width: Int = 1) {
  val widthMsg = "width must be greater than or equal 1"
  require(width >= 1, widthMsg)
}

/** Define a companion object to hold a Map of the configurations and the order
  * in which to be tested.
  *
  * Provide a meaningful configuration name for each set of parameter
  * configurations.
  * ```
  *  For sim, use lowerCamel case conventions: myConfig1, etc.
  *  For syn, use snake_case, typical for Verilog: my_config_1
  *
  *  Note that these are constants and thus follow the UpperCamelCase
  *  convention.
  * ```
  */
object AhbMasterBfmParams {
  val MainClassName = "AhbMasterBfm"
  val simConfigMap = LinkedHashMap[String, AhbMasterBfmParams](
    "config8" -> AhbMasterBfmParams(width = 8),
    "config32" -> AhbMasterBfmParams(width = 32),
    "config64" -> AhbMasterBfmParams(width = 64)
  )

  val synConfigMap = LinkedHashMap[String, AhbMasterBfmParams](
    "small_1" -> AhbMasterBfmParams(width = 1),
    "medium_64" -> AhbMasterBfmParams(width = 64),
    "large_128" -> AhbMasterBfmParams(width = 128)
  )

  // Extract config names into a space-separated string
  val synConfigs = AhbMasterBfmParams.synConfigMap
    .map { case (configName, config) => s"$configName" }
    .mkString(" ")

  // Package parameter names for import to IP Factory
  def fromMap(m: Map[String, String]): AhbMasterBfmParams = {
    AhbMasterBfmParams(
      width = m("width").toInt
    ) // extend with more params as needed
  }
}

/** Customize this companion object with your port list and desired synthesis
  * contraints.
  */
object SdcFile {
  def create(
      p: AhbMasterBfmParams,
      sdcFilePath: String
    ): Unit = {
    // Default constraints, tighten or loosen as necessary
    val period = 5.000 // ns
    val dutyCycle = 0.50
    val inputDelayPct = 0.2
    val outputDelayPct = 0.2

    // Calculated constraints, customize as needed in SdcFileData
    val inputDelay = period * inputDelayPct
    val outputDelay = period * outputDelayPct
    val fallingEdge = period * dutyCycle

    val sdcFileData =
      s"""
      |create_clock -period $period -waveform {0 $fallingEdge} clock
      |set_input_delay -clock clock $inputDelay {reset}
      |set_input_delay -clock clock $inputDelay {io_d}
      |set_input_delay -clock clock $inputDelay {io_enable}
      |set_output_delay -clock clock $outputDelay {io_q}
    """.stripMargin.trim

    println(s"Writing SDC file to $sdcFilePath")
    val sdcFileDir = new File(sdcFilePath)
    sdcFileDir.mkdirs()
    val sdcFileName = new File(s"$sdcFilePath/AhbMasterBfm.sdc")
    val sdcFile = new PrintWriter(sdcFileName)
    sdcFile.write(s"${sdcFileData}")
    sdcFile.close()
  }

}

object IpfParamsMap {
  val params = Map(
    "width" ->
      IpfParams(
        fieldType = FieldType.Field,
        pickList = List.empty,
        message = Some(AhbMasterBfmParams().widthMsg)
        // add remaining parameters as needed, here are some examples
        // "useFifo" -> IpfParams(FieldType.Toggle, List.empty, None),
        // "cacheSize" -> IpfParams(FieldType.Pick, List("32", "64", "128"), None)
      )
  )
}
