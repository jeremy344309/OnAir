package androidx.core.app

import android.content.Context

class NotificationManagerCompat private constructor() { fun areNotificationsEnabled() = true; companion object { fun from(c: Context) = NotificationManagerCompat() } }
