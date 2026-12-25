package ci.optimum.razrmessages.telephony

import android.Manifest
import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import ci.optimum.razrmessages.core.SimLine

object Sims {
    @Suppress("MissingPermission")
    fun active(context: Context): List<SimLine> {
        if (!Role.granted(context, Manifest.permission.READ_PHONE_STATE)) {
            val id = SubscriptionManager.getDefaultSmsSubscriptionId()
            return if (id >= 0) listOf(SimLine(id, 0, "SIM par défaut")) else emptyList()
        }
        val list = context.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty()
        return list.sortedBy { it.simSlotIndex }.map {
            SimLine(it.subscriptionId, it.simSlotIndex, "SIM ${it.simSlotIndex + 1} · ${it.displayName}")
        }
    }

    @Suppress("DEPRECATION")
    fun manager(context: Context, subId: Int): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java).createForSubscriptionId(subId)
        else SmsManager.getSmsManagerForSubscriptionId(subId)
}
