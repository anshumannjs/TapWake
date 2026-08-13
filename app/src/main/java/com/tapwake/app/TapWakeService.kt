package com.tapwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import rikka.shizuku.Shizuku;

class TapWakeService : Service() {

    companion object {

        const val NOTIF_ID = 42
        const val TAG = "TapWake"

        // Maximum time allowed between two taps.
        private const val DOUBLE_TAP_WINDOW_MS = 350L

        // Prevent repeated triggering immediately after locking.
        private const val COOLDOWN_MS = 1500L

        // Maximum finger movement allowed for a tap.
        //
        // If the finger moves more than this distance during
        // a single touch, the gesture is considered a swipe.
        private const val MAX_TAP_MOVEMENT_PX = 40f
    }

    // ------------------------------------------------------------------------
    // Double-tap state
    // ------------------------------------------------------------------------

    private var lastTapTime = 0L
    private var lastTriggerTime = 0L

    // ------------------------------------------------------------------------
    // Touch state
    // ------------------------------------------------------------------------

    private var touchIsDown = false

    // Position where the current finger touch started.
    private var touchStartX = -1f
    private var touchStartY = -1f

    // Latest known finger position.
    private var currentX = -1f
    private var currentY = -1f

    // Whether the current gesture has moved enough to be considered a swipe.
    private var currentGestureIsSwipe = false

    // ------------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()

        startForeground(
            NOTIF_ID,
            buildNotification()
        )

        Log.d(TAG, "TapWakeService started")

        testTouchReader()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        return START_STICKY
    }

    // ------------------------------------------------------------------------
    // Touch reader
    // ------------------------------------------------------------------------

    /**
     * Start reading the raw touchscreen input device through Shizuku.
     *
     * /dev/input/event2 has been confirmed as the touchscreen device
     * on your phone.
     */
    private fun testTouchReader() {

        Thread {

            try {

                Log.d(
                    TAG,
                    "Starting touchscreen reader"
                )

                val process = invokeNewProcess(
                    arrayOf(
                        "getevent",
                        "/dev/input/event2"
                    )
                )

                if (process == null) {

                    Log.e(
                        TAG,
                        "Could not start getevent"
                    )

                    return@Thread
                }

                Log.d(
                    TAG,
                    "getevent process started"
                )

                process.inputStream
                    .bufferedReader()
                    .useLines { lines ->

                        lines.forEach { line ->

                            processTouchEvent(line)
                        }
                    }

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Touch reader failed",
                    e
                )
            }

        }.start()
    }

    // ------------------------------------------------------------------------
    // getevent parser
    // ------------------------------------------------------------------------

    /**
     * Parse one line of getevent output.
     *
     * We care about three things:
     *
     * 1. BTN_TOUCH DOWN
     * 2. BTN_TOUCH UP
     * 3. ABS_MT_POSITION_X / Y
     *
     * Example:
     *
     * EV_ABS ABS_MT_POSITION_X 00000157
     * EV_ABS ABS_MT_POSITION_Y 0000019e
     *
     * and:
     *
     * EV_KEY BTN_TOUCH DOWN
     * EV_KEY BTN_TOUCH UP
     */
    private fun processTouchEvent(line: String) {

        val parts = line
            .trim()
            .split(Regex("\\s+"))

        if (parts.size < 3) {
            return
        }

        val type = parts[0]
        val code = parts[1]
        val value = parts[2]

        // ------------------------------------------------------------
        // Position X
        // ------------------------------------------------------------

        if (
            type == "0003" &&
            code == "0035"
        ) {

            val x = value.toLongOrNull(16)

            if (x != null) {

                currentX = x.toFloat()

                updateMovement()
            }

            return
        }

        // ------------------------------------------------------------
        // Position Y
        // ------------------------------------------------------------

        if (
            type == "0003" &&
            code == "0036"
        ) {

            val y = value.toLongOrNull(16)

            if (y != null) {

                currentY = y.toFloat()

                updateMovement()
            }

            return
        }

        // ------------------------------------------------------------
        // BTN_TOUCH
        // ------------------------------------------------------------

        if (
            type != "0001" ||
            code != "014a"
        ) {
            return
        }

        when (value) {

            // BTN_TOUCH DOWN
            "00000001" -> {

                onTouchDown()
            }

            // BTN_TOUCH UP
            "00000000" -> {

                onTouchUp()
            }
        }
    }

    // ------------------------------------------------------------------------
    // Movement tracking
    // ------------------------------------------------------------------------

    /**
     * Check how far the current finger has moved from the initial
     * touch position.
     *
     * If movement exceeds MAX_TAP_MOVEMENT_PX, this gesture becomes
     * a swipe and can no longer count as a tap.
     */
    private fun updateMovement() {

        if (!touchIsDown) {
            return
        }

        if (
            touchStartX < 0f ||
            touchStartY < 0f ||
            currentX < 0f ||
            currentY < 0f
        ) {
            return
        }

        val dx = currentX - touchStartX
        val dy = currentY - touchStartY

        val distanceSquared =
            dx * dx + dy * dy

        val thresholdSquared =
            MAX_TAP_MOVEMENT_PX * MAX_TAP_MOVEMENT_PX

        if (
            distanceSquared > thresholdSquared &&
            !currentGestureIsSwipe
        ) {

            currentGestureIsSwipe = true

            Log.d(
                TAG,
                "GESTURE MOVED TOO FAR -> SWIPE " +
                    "dx=$dx dy=$dy"
            )

            /*
             * A swipe must never participate in double-tap detection.
             *
             * Clearing lastTapTime here is important.
             *
             * Example:
             *
             * tap
             * swipe
             * tap
             *
             * Without this, the first tap and final tap could
             * accidentally be interpreted as a double tap.
             */
            lastTapTime = 0L

            Log.d(
                TAG,
                "Previous tap invalidated because current gesture is a swipe"
            )
        }
    }

    // ------------------------------------------------------------------------
    // Finger DOWN
    // ------------------------------------------------------------------------

    private fun onTouchDown() {

        if (touchIsDown) {
            return
        }

        touchIsDown = true

        currentGestureIsSwipe = false

        /*
         * getevent normally sends the position events around the
         * BTN_TOUCH event. We use the latest known coordinates.
         */
        touchStartX = currentX
        touchStartY = currentY

        Log.d(
            TAG,
            "FINGER DOWN x=$touchStartX y=$touchStartY"
        )
    }

    // ------------------------------------------------------------------------
    // Finger UP
    // ------------------------------------------------------------------------

    private fun onTouchUp() {

        if (!touchIsDown) {
            return
        }

        touchIsDown = false

        val now = System.currentTimeMillis()

        val endX = currentX
        val endY = currentY

        Log.d(
            TAG,
            "FINGER UP x=$endX y=$endY"
        )

        // ------------------------------------------------------------
        // Swipe rejection
        // ------------------------------------------------------------

        if (currentGestureIsSwipe) {

            Log.d(
                TAG,
                "Ignoring gesture: swipe detected"
            )

            currentGestureIsSwipe = false

            return
        }

        // ------------------------------------------------------------
        // Cooldown
        // ------------------------------------------------------------

        if (
            now - lastTriggerTime < COOLDOWN_MS
        ) {

            Log.d(
                TAG,
                "Touch ignored because of cooldown"
            )

            return
        }

        // ------------------------------------------------------------
        // Candidate second tap
        // ------------------------------------------------------------

        if (lastTapTime != 0L) {

            val delta =
                now - lastTapTime

            Log.d(
                TAG,
                "Time since previous tap: ${delta}ms"
            )

            if (
                delta <= DOUBLE_TAP_WINDOW_MS
            ) {

                Log.d(
                    TAG,
                    "DOUBLE TAP CANDIDATE detected"
                )

                /*
                 * Clear immediately so that even if the subsequent
                 * launcher check fails, another touch sequence starts
                 * cleanly.
                 */
                lastTapTime = 0L

                checkLauncherAndTrigger()

                return
            }
        }

        // ------------------------------------------------------------
        // First tap
        // ------------------------------------------------------------

        lastTapTime = now

        Log.d(
            TAG,
            "First tap registered at $now"
        )

        currentGestureIsSwipe = false
    }

    // ------------------------------------------------------------------------
    // Launcher check
    // ------------------------------------------------------------------------

    /**
     * Check whether Motorola Launcher is currently the foreground
     * application.
     *
     * This is deliberately performed ONLY after a candidate double
     * tap has been detected.
     *
     * This keeps the normal touch path fast.
     */
    private fun checkLauncherAndTrigger() {

        val candidateTime =
            System.currentTimeMillis()

        Thread {

            try {

                val launcherForeground =
                    isLauncherForeground()

                val checkFinishedTime =
                    System.currentTimeMillis()

                Log.d(
                    TAG,
                    "Launcher check took " +
                        "${checkFinishedTime - candidateTime}ms"
                )

                if (!launcherForeground) {

                    Log.d(
                        TAG,
                        "Double tap ignored: Launcher is not foreground"
                    )

                    return@Thread
                }

                Log.d(
                    TAG,
                    "Launcher detected"
                )

                triggerPowerToggle()

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Launcher check failed",
                    e
                )
            }

        }.start()
    }

    // ------------------------------------------------------------------------
    // Foreground launcher detection
    // ------------------------------------------------------------------------

    private fun isLauncherForeground(): Boolean {

        return try {

            val start =
                System.currentTimeMillis()

            val process = invokeNewProcess(
                arrayOf(
                    "dumpsys",
                    "window"
                )
            )

            if (process == null) {

                Log.e(
                    TAG,
                    "Could not run dumpsys window"
                )

                return false
            }

            val output =
                process.inputStream
                    .bufferedReader()
                    .use {
                        it.readText()
                    }

            val currentFocus =
                output
                    .lineSequence()
                    .firstOrNull {
                        it.contains(
                            "mCurrentFocus="
                        )
                    }

            val launcher =
                currentFocus?.contains(
                    "com.motorola.launcher3"
                ) == true

            val elapsed =
                System.currentTimeMillis() - start

            Log.d(
                TAG,
                "Foreground package check: " +
                    "launcher=$launcher " +
                    "took=${elapsed}ms"
            )

            if (currentFocus != null) {

                Log.d(
                    TAG,
                    "Current focus: $currentFocus"
                )
            }

            launcher

        } catch (e: Exception) {

            Log.e(
                TAG,
                "Failed to determine foreground window",
                e
            )

            false
        }
    }

    // ------------------------------------------------------------------------
    // Trigger power command
    // ------------------------------------------------------------------------

    private fun triggerPowerToggle() {

        lastTriggerTime =
            System.currentTimeMillis()

        val triggerTime =
            lastTriggerTime

        Log.d(
            TAG,
            "Triggering power toggle at $triggerTime"
        )

        Thread {

            try {

                val commandStart =
                    System.currentTimeMillis()

                ShizukuCommandExecutor.shortPressPower()

                val commandEnd =
                    System.currentTimeMillis()

                Log.d(
                    TAG,
                    "Power command executed " +
                        "commandTime=${commandEnd - commandStart}ms " +
                        "totalSinceTrigger=${commandEnd - triggerTime}ms"
                )

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Power command failed",
                    e
                )
            }

        }.start()
    }

    // ------------------------------------------------------------------------
    // Shizuku process
    // ------------------------------------------------------------------------

    /**
     * Start a Shizuku process using reflection.
     *
     * Reflection is used here so we don't directly depend on the
     * Shizuku class at compile time.
     */
    private fun invokeNewProcess(
        command: Array<out String>
    ): Process? {

        return try {

            val method =
                Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )

            method.isAccessible = true

            method.invoke(
                null,
                arrayOf(*command),
                null,
                null
            ) as Process

        } catch (e: Throwable) {

            Log.e(
                TAG,
                "Shizuku process failed",
                e
            )

            null
        }
    }

    // ------------------------------------------------------------------------
    // Service
    // ------------------------------------------------------------------------

    override fun onBind(
        intent: Intent?
    ): IBinder? {

        return null
    }

    override fun onDestroy() {

        Log.d(
            TAG,
            "TapWakeService destroyed"
        )

        super.onDestroy()
    }

    // ------------------------------------------------------------------------
    // Notification
    // ------------------------------------------------------------------------

    private fun buildNotification(): Notification {

        val channelId =
            "tapwake_channel"

        if (
            Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.O
        ) {

            val channel =
                NotificationChannel(
                    channelId,
                    "Tap to Wake",
                    NotificationManager.IMPORTANCE_MIN
                )

            val manager =
                getSystemService(
                    NotificationManager::class.java
                )

            manager.createNotificationChannel(
                channel
            )
        }

        return NotificationCompat.Builder(
            this,
            channelId
        )
            .setContentTitle(
                "TapWake active"
            )
            .setContentText(
                "Listening for double-tap touchscreen input"
            )
            .setSmallIcon(
                android.R.drawable.ic_lock_idle_alarm
            )
            .setPriority(
                NotificationCompat.PRIORITY_MIN
            )
            .build()
    }
}