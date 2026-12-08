package com.example.camguard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context

/** 실제 카메라 차단. Device Owner로 등록돼 있을 때만 동작하고, 아니면 시뮬레이션으로 남는다. */
class AdminReceiver : DeviceAdminReceiver() {
    companion object {
        private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

        fun isDeviceOwner(ctx: Context) = dpm(ctx).isDeviceOwnerApp(ctx.packageName)

        fun isCameraBlocked(ctx: Context) = dpm(ctx).getCameraDisabled(null)

        /** 카메라 차단/허용. 실제로 적용됐으면 true */
        fun setCameraBlocked(ctx: Context, blocked: Boolean): Boolean {
            if (!isDeviceOwner(ctx)) return false
            dpm(ctx).setCameraDisabled(ComponentName(ctx, AdminReceiver::class.java), blocked)
            return true
        }

        /** 카메라를 풀고 Device Owner를 내려놓는다. 이후 앱을 일반 앱처럼 삭제할 수 있다. */
        fun releaseOwner(ctx: Context) {
            setCameraBlocked(ctx, false)
            dpm(ctx).clearDeviceOwnerApp(ctx.packageName)
        }
    }
}
