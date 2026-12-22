package io.github.xnicolas99.zeiterfassung

import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class UpdateIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx = instrumentation.targetContext

    @Test fun installedApkCannotImpersonateAnUpgrade() {
        val file = File(ctx.applicationInfo.sourceDir)
        assertTrue(file.isFile)
        val info = ctx.packageManager.getPackageArchiveInfo(file.absolutePath,
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
        assertEquals(ctx.packageName, info?.packageName)
        assertTrue(requireNotNull(info?.signingInfo).apkContentsSigners.isNotEmpty())
        val declared = VerifiedMetadata(PublishedRelease("v9.9.9", file.length(), ""),
            BuildConfig.VERSION_CODE + 1L, "0".repeat(64))
        assertThrows(IllegalArgumentException::class.java) { ctx.verifyApk(file, declared) }
    }

    @Test fun clockWidgetUsesSupportedRemoteViews() {
        instrumentation.runOnMainSync {
            val content = RemoteViews(ctx.packageName, R.layout.worklog_widget).apply(ctx, FrameLayout(ctx))
            assertEquals("Arbeit beginnen", content.findViewById<TextView>(R.id.widget_action).text.toString())
            assertEquals("Feierabend", content.findViewById<TextView>(R.id.widget_end).text.toString())
        }
    }
}
