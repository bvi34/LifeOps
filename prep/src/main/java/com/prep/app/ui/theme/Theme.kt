package com.prep.app.ui.theme

import androidx.compose.runtime.Composable
import com.operations.backupkit.AppId
import com.operations.suite.ui.SuiteTheme

/** The suite's theme, wearing Prep's colour — see the note on `PeopleTheme`, which this mirrors. */
@Composable
fun PrepTheme(content: @Composable () -> Unit) {
    SuiteTheme(appId = AppId.PREP, content = content)
}
