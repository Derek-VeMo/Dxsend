package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("NubeLocal", appName)
  }

  @Test
  fun `mainActivity launches and navigates across main tabs`() {
    composeTestRule.onNodeWithTag("toggle_server_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tab_connect").assertIsDisplayed().performClick()
    composeTestRule.onNodeWithTag("scan_network_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tab_saved").assertIsDisplayed().performClick()
  }
}
