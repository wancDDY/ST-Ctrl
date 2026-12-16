package com.tavern.app

import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.tavern.app.node.NodeRunner
import com.tavern.app.node.NodeState
import com.tavern.app.service.TavernForegroundService
import com.tavern.app.util.AssetExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the start the entry screen asks for: an already running core is entered directly, a
 * stopped one gets the node started and the wait that follows. Kept beside the activity so the
 * host file stays within its size.
 */
internal fun MainActivity.doStartTavern() {
        val currentState = NodeState.state.value
        Log.i("MainActivity", "Starting Node from state=$currentState")
        if (currentState == NodeState.State.RUNNING) {
            if (composeScreen.value != "webview") showConsole(NodeState.port.value)
            return
        }
        if (currentState == NodeState.State.STARTING) return
        if (currentState == NodeState.State.STOPPING) {
            lifecycleScope.launch {
                while (NodeState.state.value == NodeState.State.STOPPING) {
                    kotlinx.coroutines.delay(100)
                }
                doStartTavern()
            }
            return
        }
        nodeStoppedByUser = false
        // Atomic lock prevents concurrent startup.
        if (!MainActivity.starting.compareAndSet(false, true)) return
        NodeState.beginStart()

        lifecycleScope.launch {
            try {
                NodeState.setStarting()
                NodeState.setProgress(0.01f, "检查核心代码…")

                // Reset any stale native state from previous failed attempt — no-op
                // in the main process: Node always lives in :node process.

                // A killed update leaves the reader's data in a backup folder and may leave no
                // core at all. Put that back before anything decides the core needs extracting:
                // extracting first would hand out a fresh core with an empty data directory.
                withContext(Dispatchers.IO) {
                    com.tavern.app.update.CoreUpdater.recoverInterruptedUpdate(this@doStartTavern)
                }

                // Extract core, map progress 0→30%
                val needsExtract = AssetExtractor.needsExtraction(this@doStartTavern)

                val coreDir = if (needsExtract) {
                    // Installing a build ends the UI process only; a :node left from the previous
                    // one keeps serving out of the directory this is about to rewrite.
                    withContext(Dispatchers.IO) { stopStaleNode(this@doStartTavern) }
                    NodeState.setProgress(0.05f, "正在解压核心代码…")
                    com.tavern.app.log.TavernLog.boot('i', "开始解压核心代码…")
                    val extracted = withContext(Dispatchers.IO) {
                        AssetExtractor.extractCore(
                            this@doStartTavern,
                            onEntry = { entries ->
                                // The archive has no readable total, so the caption
                                // carries the work done while the bar stays honest
                                // about not knowing the end.
                                NodeState.setUnmeasuredProgress(0.05f, "正在解压核心代码… $entries 项")
                            },
                            onPhase = { phase ->
                                // Restoring the reader's data has no entry count of its own;
                                // saying nothing there is what made a slow restore look like
                                // a stalled extraction.
                                NodeState.setUnmeasuredProgress(0.25f, phase)
                            },
                        )
                    }
                    val dir = extracted.getOrElse {
                        com.tavern.app.log.TavernLog.boot('e', "核心解压失败：${it.message}")
                        NodeState.setError("核心代码解压失败：${it.message}")
                        return@launch
                    }
                    com.tavern.app.log.TavernLog.boot('i', "核心解压完成")
                    NodeState.setProgress(0.25f, "解压完成")
                    dir
                } else {
                    NodeState.setProgress(0.25f, "核心代码已就绪")
                    AssetExtractor.getCoreDir(this@doStartTavern)
                }
                // Start Node, map progress 30→95%
                // Populate engine heuristics
                val settingsFile = java.io.File(coreDir, "data/default-user/settings.json")
                com.tavern.app.console.SettingsState.heuristicBackupKb =
                    if (settingsFile.exists()) settingsFile.length() / 1024 else 0
                val am = getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                val memInfo = android.app.ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                com.tavern.app.console.SettingsState.heuristicTotalRamMb = memInfo.totalMem / (1024 * 1024)
                com.tavern.app.console.SettingsState.heuristicIsEmulator =
                    com.tavern.app.util.DeviceDetector.isEmulator()

                val lanIp = try {
                    java.net.NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { ifc ->
                        ifc.inetAddresses?.toList() ?: emptyList()
                    }?.firstOrNull { addr ->
                        !addr.isLoopbackAddress && addr is java.net.Inet4Address && addr.isSiteLocalAddress
                    }?.hostAddress ?: ""
                } catch (_: Exception) { "" }
                com.tavern.app.ApplicationState.lanIp = lanIp

                // Compute perf params in the MAIN process and ship them to
                // :node via SharedPreferences — UI and Node stay consistent.
                com.tavern.app.console.SettingsState.preparePerfParams(this@doStartTavern)
                com.tavern.app.console.SettingsState.writeTavernServerOpts(this@doStartTavern, coreDir)
                withContext(Dispatchers.IO) {
                    com.tavern.app.update.CoreUpdater.ensureRuntimePatches(
                        this@doStartTavern,
                        coreDir
                    )
                }

                // Node always runs in the :node process — ask TavernForegroundService
                // to start it there. Progress/state comes back via NodeState broadcasts.
                NodeState.setProgress(0.3f, "等待服务就绪…")
                com.tavern.app.node.NodeRunner.requestStart(this@doStartTavern)

                // No WebView warm-up in this flow. Creating it loads the whole tavern page — a
                // 700 KB document plus its scripts — on the main thread, and doing that during
                // startup starved the wait loop of its suspensions: the state machine stayed at
                // STARTING and the entry screen stopped reacting to input, while the core itself
                // was already answering. The WebView is created on demand when a page is opened.

                // Wait for RUNNING (or ERROR) broadcast, or detect health directly —
                // belt-and-braces in case :node is already up and never re-broadcasts.
                //
                // The port comes from settings, not from NodeState: the service reads
                // it from settings when it starts, so after a port change that state
                // still holds the previous run's port and this loop would poll the old
                // one until the boot timed out — which left the entry dialog sitting at
                // the end of its progress bar with the service actually up.
                val port = com.tavern.app.console.SettingsState.nodePort()
                NodeState.setPort(port)
                // A plain background thread keeps the answer fresh. The wait loop below only
                // reads it and sleeps, so nothing it does can be starved out of a dispatcher
                // or parked inside a probe.
                val coreAnswering = java.util.concurrent.atomic.AtomicBoolean(false)
                val portProbe = Thread {
                    var ticks = 0
                    while (!Thread.currentThread().isInterrupted) {
                        val open = try {
                            com.tavern.app.node.NodeRunner.isPortOpen(port)
                        } catch (_: Exception) {
                            false
                        }
                        coreAnswering.set(open)
                        ticks += 1
                        if (ticks % 6 == 0) {
                            com.tavern.app.log.BootTrace.log(
                                this@doStartTavern,
                                "probe open=$open state=${NodeState.state.value.name}",
                            )
                        }
                        try {
                            Thread.sleep(500)
                        } catch (_: InterruptedException) {
                            return@Thread
                        }
                    }
                }
                portProbe.isDaemon = true
                portProbe.start()
                var announcedListening = false
                var lastWaitLine = ""
                var waitIterations = 0
                val finalState = withTimeoutOrNull(com.tavern.app.node.NodeRunner.STARTUP_TIMEOUT_MS) {
                    while (true) {
                        val s = NodeState.state.value
                        if (s == NodeState.State.RUNNING || s == NodeState.State.ERROR) break
                        // Read-only: the probe thread owns the network call.
                        val listening = coreAnswering.get()
                        // Answering on its own port is the fact that decides the boot: the health
                        // probe adds a second deadline, and asking the ActivityManager for the node
                        // process could park this loop on its own.
                        if (listening) {
                            Log.i("MainActivity", "Adopting the running service on port $port")
                            NodeState.setRunning(port)
                            break
                        }
                        waitIterations += 1
                        val waitLine = "wait state=${s.name} listening=$listening port=$port"
                        // A heartbeat every few seconds is what tells a stalled loop from a loop
                        // that simply has nothing new to report.
                        if (waitLine != lastWaitLine || waitIterations % 10 == 0) {
                            lastWaitLine = waitLine
                            com.tavern.app.log.BootTrace.log(
                                this@doStartTavern,
                                "$waitLine iter=$waitIterations",
                            )
                        }
                        // Without this suspension the loop spins as fast as the probes return:
                        // the main thread never gets a chance to draw or handle input, and the
                        // startup timeout never fires because nothing ever suspends.
                        kotlinx.coroutines.delay(500)
                    }
                    NodeState.state.value
                }
                portProbe.interrupt()

                NodeState.setProgress(0.97f, "加载核心界面…")

                when (finalState) {
                    NodeState.State.RUNNING -> {
                        // A fresh session: the next timeout may use its own retry.
                        lateNodeRetryUsed = false
                        keepAliveMonitor.schedule()
                        startNodeHeartbeat()
                        // Start LAN proxy if user has it enabled in settings
                        MainActivity.startLanProxyIfNeededStatic(port)
                        com.tavern.app.log.TavernLog.boot('i', "核心服务就绪 (port=$port)")
                        // The console comes up after the first boot only while it is the
                        // surface that should be in front: a page opened from the entry
                        // dialog clears consoleShown on its way in, and this branch used
                        // to take that as "show the console" and cover the page it had
                        // just opened.
                        if (!consoleShown && composeScreen.value != "webview") {
                            // Trigger the switch while the brand zoom-fade is still
                            // running (~280ms into the 420ms animation) so the
                            // console fades in over it — no empty gap.
                            kotlinx.coroutines.delay(280)
                            showConsole(port)
                        }
                    }
                    NodeState.State.ERROR -> {
                        com.tavern.app.log.TavernLog.boot('e', "启动失败：${NodeState.lastError.value ?: "未知"}")
                        NodeState.setError(NodeState.lastError.value ?: "核心服务启动失败")
                    }
                    else -> {
                        com.tavern.app.log.TavernLog.boot('e', "启动超时（STARTUP_TIMEOUT_MS=${com.tavern.app.node.NodeRunner.STARTUP_TIMEOUT_MS}）")
                        NodeState.setError("启动超时，请检查日志")
                        watchForLateNodeStart(port)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                MainActivity.starting.set(false)
                NodeState.endStart()
                throw e  // don't swallow cancellation
            } catch (e: Exception) {
                NodeState.setError(e.message ?: "未知异常")
                MainActivity.starting.set(false)
                NodeState.endStart()
            } finally {
                MainActivity.starting.set(false)  // safety net for Error subtypes (OOM etc.)
                NodeState.endStart()
                // A tap on the tavern made while this boot ran is honoured on RUNNING;
                // nothing else moves on its own now that the console stays put.
            }
        }
    }