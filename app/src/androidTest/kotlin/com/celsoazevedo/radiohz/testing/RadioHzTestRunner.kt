package com.celsoazevedo.radiohz.testing

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner

/**
 * The emulator tests' runner: Android's, starting [TestRadioHzApplication] in place of the app's
 * application, so that every emulator test runs the real app against local servers.
 */
class RadioHzTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader, className: String, context: Context): Application =
        super.newApplication(cl, TestRadioHzApplication::class.java.name, context)
}
