// SPDX-FileCopyrightText: Rocksavage Technology, Inc.
// SPDX-License-Identifier: Apache-2.0

package org.chiselware.cores.o02.t002.ahbmasterbfm

import scala.collection.mutable.LinkedHashMap

/** Configuration for one simulation-only AHB-Lite master driver.
  *
  * These widths must match the connected hardware interface. Clock stepping is
  * supplied by the simulation test.
  *
  * @param addrWidth
  *   Address width in bits, from 16 through 32.
  * @param dataWidth
  *   Data bus width in bits: 8, 16, or 32.
  */
case class AhbMasterBfmDriverParams(
    addrWidth: Int = 32,
    dataWidth: Int = 32) {

  require(
    addrWidth >= 16 && addrWidth <= 32,
    "addrWidth must be between 16 and 32"
  )

  require(
    Set(8, 16, 32).contains(dataWidth),
    "dataWidth must be 8, 16, or 32"
  )
}

/** Configurations to exercise once the simulation driver is implemented.
  *
  * Default and maximum intentionally have identical width values because the
  * documented defaults already select the largest supported widths.
  */
object AhbMasterBfmDriverParams {
  val simConfigMap = LinkedHashMap[String, AhbMasterBfmDriverParams](
    "default" -> AhbMasterBfmDriverParams(),
    "minimum" -> AhbMasterBfmDriverParams(
      addrWidth = 16,
      dataWidth = 8
    ),
    "maximum" -> AhbMasterBfmDriverParams(
      addrWidth = 32,
      dataWidth = 32
    ),
    "data16" -> AhbMasterBfmDriverParams(
      addrWidth = 32,
      dataWidth = 16
    )
  )
}
