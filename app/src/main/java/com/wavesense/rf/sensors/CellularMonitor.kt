package com.wavesense.rf.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import com.wavesense.rf.model.CellularSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CellularMonitor(context: Context) {
    private val telephonyManager =
        context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private val _snapshot = MutableStateFlow(CellularSnapshot())
    val snapshot: StateFlow<CellularSnapshot> = _snapshot.asStateFlow()

    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                _snapshot.value = readCellSnapshot()
                delay(3_000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    @SuppressLint("MissingPermission")
    private fun readCellSnapshot(): CellularSnapshot {
        val tm = telephonyManager ?: return CellularSnapshot()
        val operator = try {
            tm.networkOperatorName.orEmpty()
        } catch (_: Exception) {
            ""
        }
        val cells = try {
            tm.allCellInfo ?: emptyList()
        } catch (_: SecurityException) {
            return CellularSnapshot(operatorName = operator, radioType = "Permission needed")
        } catch (_: Exception) {
            emptyList()
        }

        val registered = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull()
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && registered is CellInfoNr -> {
                val ss = registered.cellSignalStrength as? CellSignalStrengthNr
                val id = registered.cellIdentity as? android.telephony.CellIdentityNr
                CellularSnapshot(
                    radioType = "5G NR",
                    operatorName = operator,
                    rsrpDbm = ss?.ssRsrp?.takeIf { it != Int.MAX_VALUE },
                    rsrqDb = ss?.ssRsrq?.takeIf { it != Int.MAX_VALUE },
                    rssnrDb = ss?.ssSinr?.takeIf { it != Int.MAX_VALUE },
                    pci = id?.pci?.takeIf { it != Int.MAX_VALUE },
                    channelNumber = id?.nrarfcn?.takeIf { it != Int.MAX_VALUE }
                )
            }

            registered is CellInfoLte -> {
                val ss: CellSignalStrengthLte = registered.cellSignalStrength
                val id = registered.cellIdentity
                CellularSnapshot(
                    radioType = "4G LTE",
                    operatorName = operator,
                    rsrpDbm = ss.rsrp.takeIf { it != Int.MAX_VALUE },
                    rsrqDb = ss.rsrq.takeIf { it != Int.MAX_VALUE },
                    rssnrDb = ss.rssnr.takeIf { it != Int.MAX_VALUE },
                    pci = id.pci.takeIf { it != Int.MAX_VALUE },
                    channelNumber = id.earfcn.takeIf { it != Int.MAX_VALUE }
                )
            }

            else -> CellularSnapshot(
                radioType = if (operator.isNotBlank()) "Cellular" else "No Signal",
                operatorName = operator
            )
        }
    }
}
