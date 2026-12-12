package com.vitriso.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/** Các SIM dùng để gọi. Máy hai SIM có hai tài khoản; chưa có quyền đọc trạng thái điện thoại thì rỗng. */
object Sims {
    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    fun accounts(ctx: Context): List<PhoneAccountHandle> {
        if (!hasPermission(ctx)) return emptyList()
        return try {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.callCapablePhoneAccounts.filter { h ->
                tm.getPhoneAccount(h)?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true
            }
        } catch (e: SecurityException) {
            emptyList()
        }
    }
}
