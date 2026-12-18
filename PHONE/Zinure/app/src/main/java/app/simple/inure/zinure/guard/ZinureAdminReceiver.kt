package app.simple.inure.zinure.guard

import android.app.admin.DeviceAdminReceiver

/**
 * Zinure as a device administrator, asked for in Preferences → Development. It uses no
 * policy at all (res/xml/zinure_device_admin.xml): nothing on the phone is locked,
 * wiped or watched. Only the system may bind it (BIND_DEVICE_ADMIN).
 */
class ZinureAdminReceiver : DeviceAdminReceiver()
