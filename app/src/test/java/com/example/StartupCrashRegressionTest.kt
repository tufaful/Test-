package com.example

import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.LocaleHelper
import com.example.runtime.php.PhpRuntimeManager
import com.example.runtime.php.PhpRuntimeStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartupCrashRegressionTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityLaunchesWithoutAutoStartingServicesOrCrashingOnMissingPhp() {
        composeTestRule.waitForIdle()
        val app = composeTestRule.activity.application as OpenHostApp
        val serverState = app.container.siteServerManager.state.value
        assertFalse("Web server must not auto-start on launch", serverState.isRunning)
        assertFalse("Transfer server must not auto-start on launch", serverState.transferRunning)
        assertFalse("File Drop must not auto-start on launch", serverState.dropRunning)

        val status = app.container.phpRuntime.detectRuntime()
        assertTrue("Expected NotBundled when native PHP binaries are absent", status is PhpRuntimeStatus.NotBundled)
        composeTestRule.onNodeWithTag("toggle_server_button").assertExists()
    }

    @Test
    fun localeHelperPreservesActivityContextWrapperChain() {
        val activity = composeTestRule.activity
        val wrapped = LocaleHelper.wrapContext(activity, "bn")
        assertTrue("Wrapped context must be a ContextWrapper", wrapped is ContextWrapper)
        assertSame(
            "Wrapped context must retain the hosting Activity as baseContext",
            activity,
            (wrapped as ContextWrapper).baseContext
        )
    }

    @Test
    fun settingsBackHandlerAndSitesTransferLauncherWorkAfterLaunch() {
        composeTestRule.waitForIdle()
        // Open Settings (exercises BackHandler / LocalOnBackPressedDispatcherOwner)
        composeTestRule.onNodeWithTag("settings_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("বাংলা").performClick()
        composeTestRule.waitForIdle()
        // Switch back to English and return home
        composeTestRule.onNodeWithText("English").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_server_button").assertExists()

        // Jump to Sites -> Wi-Fi Transfer tab (exercises rememberLauncherForActivityResult)
        composeTestRule.onNodeWithText("Sites").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Wi-Fi Transfer").performClick()
        composeTestRule.waitForIdle()

        // Open Code tab (exercises native Compose syntax-highlighted editor + clean switching)
        composeTestRule.onNodeWithText("Code").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("code_editor_input").assertExists()
        composeTestRule.onNodeWithText("Server").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_server_button").assertExists()
    }

    @Test
    fun syntaxHighlighterPreservesTextLengthAcrossLanguages() {
        val samples = mapOf(
            "php" to "<?php \$url = \"https://example.com//path\"; echo \$url; /* ok */ return true;",
            "html" to "<!-- note --><div class=\"card\">Hello</div>",
            "json" to "{\"ok\": true, \"count\": 42, \"msg\": \"hi\"}",
            "css" to "body { color: #fff; font-size: 14px; /* c */ }",
            "sql" to "-- query\nSELECT id, name FROM users WHERE id = 1;",
            "yaml" to "server:\n  port: 8080 # main\n  lan: false",
            "md" to "# Title\nUse `openhost` and **bold** [docs](https://example.com)"
        )
        samples.forEach { (lang, code) ->
            val styled = com.example.feature.editor.SyntaxHighlighter.highlight(
                code,
                lang,
                com.example.ui.theme.DarkSyntaxPalette
            )
            org.junit.Assert.assertEquals("Text must be unchanged for $lang", code, styled.text)
            assertTrue("Expected style spans for $lang", styled.spanStyles.isNotEmpty())
        }
    }

    @Test
    fun phpRuntimeHandlesNullNativeLibraryDirGracefully() {
        val base = ApplicationProvider.getApplicationContext<android.content.Context>()
        val nullLibContext = object : ContextWrapper(base) {
            override fun getApplicationInfo(): ApplicationInfo =
                ApplicationInfo(base.applicationInfo).apply { nativeLibraryDir = null }
        }
        val tmpRuntime = File(base.cacheDir, "php_null_lib_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val mgr = PhpRuntimeManager(nullLibContext, tmpRuntime)
            val status = mgr.detectRuntime(forceRefresh = true)
            assertTrue("Expected NotBundled for null nativeLibraryDir", status is PhpRuntimeStatus.NotBundled)
        } finally {
            tmpRuntime.deleteRecursively()
        }
    }
}
