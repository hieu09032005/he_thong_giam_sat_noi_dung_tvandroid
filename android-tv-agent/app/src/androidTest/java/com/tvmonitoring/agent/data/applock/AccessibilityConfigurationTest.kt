package com.tvmonitoring.agent.data.applock

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.service.AppLockAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityConfigurationTest {
    @Test fun androidDiscoversServiceWithWindowEventsAndNoContentOrKeyFiltering() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val info = manager.installedAccessibilityServiceList.single {
            it.resolveInfo.serviceInfo.name == AppLockAccessibilityService::class.java.name
        }
        assertEquals(Manifest.permission.BIND_ACCESSIBILITY_SERVICE, info.resolveInfo.serviceInfo.permission)
        assertEquals(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, info.eventTypes)
        assertEquals(0, info.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT)
        assertEquals(0, info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS)
    }
}
