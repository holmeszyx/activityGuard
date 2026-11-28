package com.activityGuard.confuseapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 
 * created on 2026/11/28
 * @author holmes
 */
class MyBroadcase : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        Log.d("broad", "receive: ${intent?.action}")
    }

}