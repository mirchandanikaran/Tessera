package app.tessera.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.widget.Toast

/** One SIM card. [id] is Android's subscription id. */
class Sim(val id: Int, val name: String)

/** The SIM cards in the phone, and starting a call on one of them. */
@SuppressLint("MissingPermission")
object Sims {
    fun texting(c: Context): List<Sim> = if (!c.has(Manifest.permission.READ_PHONE_STATE)) emptyList() else runCatching {
        c.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }.map {
            Sim(it.subscriptionId, "SIM ${it.simSlotIndex + 1} \u00b7 ${it.displayName}")
        }
    }.getOrDefault(emptyList())

    fun calling(c: Context): List<Pair<PhoneAccountHandle, String>> = if (!c.has(Manifest.permission.READ_PHONE_STATE)) emptyList() else runCatching {
        val tm = c.getSystemService(TelecomManager::class.java)
        tm.callCapablePhoneAccounts.map { h -> h to tm.getPhoneAccount(h)?.label?.toString().orEmpty().ifBlank { h.id } }
            .let { l -> if (l.map { it.second }.distinct().size < l.size) l.mapIndexed { i, (h, n) -> h to "SIM ${i + 1} \u00b7 $n" } else l }
    }.getOrDefault(emptyList())

    fun carrier(c: Context) = runCatching { c.getSystemService(TelephonyManager::class.java).networkOperatorName }.getOrNull().orEmpty().ifBlank { "PHONE" }.uppercase()

    private fun urgent(c: Context, n: String) = runCatching { c.getSystemService(TelephonyManager::class.java).isEmergencyNumber(n) }.getOrDefault(false)

    /** Starts a call. Without permission to, it hands the number to the phone's own dialler instead. [pick] always asks which SIM. */
    fun call(a: Activity, skin: Skin, number: String, pick: Boolean = false) {
        val n = number.trim()
        if (n.isEmpty()) return
        if (!a.has(Manifest.permission.CALL_PHONE)) { handOver(a, n); return }
        val tm = a.getSystemService(TelecomManager::class.java)
        // Codes that change a SIM's PIN are for the phone itself, not for a call.
        if (n.endsWith("#") && (n.startsWith("**04") || n.startsWith("**05")) && runCatching { tm.handleMmi(n) }.getOrDefault(false)) return
        val sims = calling(a)
        val usual = runCatching { tm.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL) }.getOrNull()
        if (sims.size > 1 && !urgent(a, n) && (pick || usual == null))
            a.choose(skin, "call with", sims.map { (h, name) -> name to { place(a, tm, Uri.fromParts("tel", n, null), h) } })
        else place(a, tm, Uri.fromParts("tel", n, null), null)
    }

    fun voicemail(a: Activity) = place(a, a.getSystemService(TelecomManager::class.java), Uri.fromParts("voicemail", "", null), null)

    private fun place(a: Activity, tm: TelecomManager, uri: Uri, on: PhoneAccountHandle?) {
        val extras = Bundle().apply { if (on != null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, on) }
        runCatching { tm.placeCall(uri, extras) }.onFailure { Toast.makeText(a, "Couldn't start the call", Toast.LENGTH_LONG).show() }
    }

    private fun handOver(a: Activity, n: String) {
        val i = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", n, null))
        val other = a.getSystemService(TelecomManager::class.java).let { tm -> tm.defaultDialerPackage?.takeIf { it != a.packageName } ?: tm.systemDialerPackage }
        try { a.startActivity(i.setPackage(other)) } catch (e: ActivityNotFoundException) { Toast.makeText(a, "No phone app found", Toast.LENGTH_LONG).show() }
    }

    /** Codes that act as soon as the last character is typed. Returns true if [typed] was one. */
    fun special(a: Activity, typed: String): Boolean {
        if (typed == "*#06#") {
            Toast.makeText(a, "Your phone's IMEI is listed here", Toast.LENGTH_LONG).show()
            runCatching { a.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
            return true
        }
        val code = Regex("""\*#\*#(\d+)#\*#\*""").matchEntire(typed)?.groupValues?.get(1) ?: return false
        return runCatching { a.getSystemService(TelephonyManager::class.java).sendDialerSpecialCode(code) }.isSuccess
    }
}
