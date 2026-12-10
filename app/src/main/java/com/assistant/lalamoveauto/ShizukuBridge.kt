package com.assistant.lalamoveauto

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku

enum class ShizukuState {
    NOT_INSTALLED,
    STOPPED,
    NO_PERMISSION,
    BINDING,
    CONNECTED
}

object ShizukuBridge {
    const val REQUEST_CODE = 2301
    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

    private val stateFlow = MutableStateFlow(ShizukuState.STOPPED)
    val state = stateFlow.asStateFlow()

    @Volatile
    private var readerService: IShizukuReaderService? = null
    private var initialized = false
    private var appContext: Context? = null

    private val binderReceivedListener by lazy {
        Shizuku.OnBinderReceivedListener { refreshAndBind() }
    }
    private val binderDeadListener by lazy {
        Shizuku.OnBinderDeadListener {
            readerService = null
            refreshAndBind()
        }
    }
    private val permissionListener by lazy {
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE && grantResult == PackageManager.PERMISSION_GRANTED) {
                refreshAndBind()
            } else {
                refreshStatusOnly()
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            readerService = IShizukuReaderService.Stub.asInterface(binder)
            stateFlow.value = if (readerService != null) ShizukuState.CONNECTED else ShizukuState.BINDING
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            readerService = null
            refreshStatusOnly()
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!initialized) {
            initialized = true
            try {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionListener)
            } catch (_: Throwable) {
            }
        }
        refreshAndBind()
    }

    fun isConnected(): Boolean = readerService?.asBinder()?.isBinderAlive == true

    fun refreshStatusOnly() {
        val ctx = appContext
        if (ctx != null && !isShizukuInstalled(ctx)) {
            stateFlow.value = ShizukuState.NOT_INSTALLED
            return
        }
        val alive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!alive) {
            readerService = null
            stateFlow.value = ShizukuState.STOPPED
            return
        }
        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
        if (!granted) {
            readerService = null
            stateFlow.value = ShizukuState.NO_PERMISSION
            return
        }
        stateFlow.value = if (isConnected()) ShizukuState.CONNECTED else ShizukuState.BINDING
    }

    fun refreshAndBind() {
        refreshStatusOnly()
        if (stateFlow.value == ShizukuState.BINDING) {
            bindService()
        }
    }

    fun requestPermissionOrBind() {
        refreshStatusOnly()
        when (stateFlow.value) {
            ShizukuState.NO_PERMISSION -> {
                try {
                    Shizuku.requestPermission(REQUEST_CODE)
                } catch (_: Throwable) {
                }
            }
            ShizukuState.BINDING -> bindService()
            else -> Unit
        }
    }

    private fun bindService() {
        val ctx = appContext ?: return
        if (isConnected()) {
            stateFlow.value = ShizukuState.CONNECTED
            return
        }
        try {
            val args = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, ShizukuReaderService::class.java.name))
                .daemon(false)
                .processNameSuffix("shizuku_reader")
                .debuggable(false)
                .version(9)
            Shizuku.bindUserService(args, connection)
        } catch (_: Throwable) {
        }
    }

    fun isShizukuInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    internal fun captureDriverFrame(targetPackage: String): DriverFrame? {
        val svc = readerService ?: return null
        if (!svc.asBinder().isBinderAlive) {
            readerService = null
            refreshStatusOnly()
            return null
        }
        return try {
            val raw = svc.dumpWindowTree(targetPackage)
            if (raw.isBlank()) return null
            parseFrameJson(raw)
        } catch (_: Throwable) {
            null
        }
    }

    internal fun classifyCardPayment(bounds: Box): PaymentMethod? {
        val svc = readerService ?: return null
        if (!svc.asBinder().isBinderAlive) return null
        return try {
            when (svc.classifyCardPayment(bounds.left, bounds.top, bounds.right, bounds.bottom)) {
                1 -> PaymentMethod.CASH
                2 -> PaymentMethod.NON_CASH
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun tap(x: Float, y: Float): Boolean {
        val svc = readerService ?: return false
        return try {
            svc.tap(x, y)
        } catch (_: Throwable) {
            false
        }
    }

    internal fun swipe(lane: SwipeLane, durationMs: Long): Boolean {
        val svc = readerService ?: return false
        return try {
            svc.swipe(lane.from, lane.y, lane.to, lane.y, durationMs)
        } catch (_: Throwable) {
            false
        }
    }

    internal fun parseFrameJson(raw: String): DriverFrame? {
        val obj = JSONObject(raw)
        val windowId = obj.optInt("windowId", 1)
        val rootJson = obj.optJSONObject("root") ?: return null
        val rootBlock = parseBlockJson(rootJson)
        return DriverFrame(windowId, rootBlock)
    }

    private fun parseBlockJson(obj: JSONObject): VisibleBlock {
        val id = obj.optString("id", "")
        val textsArr = obj.optJSONArray("texts") ?: JSONArray()
        val fields = mutableListOf<Field>()
        for (i in 0 until textsArr.length()) {
            val normalized = OrderRules.normalize(textsArr.optString(i, ""))
            if (normalized.isNotEmpty()) fields.add(Field(id, normalized))
        }
        val childrenArr = obj.optJSONArray("children") ?: JSONArray()
        val children = mutableListOf<VisibleBlock>()
        for (i in 0 until childrenArr.length()) {
            childrenArr.optJSONObject(i)?.let { children.add(parseBlockJson(it)) }
        }
        val pathArr = obj.optJSONArray("path") ?: JSONArray()
        val path = List(pathArr.length()) { idx -> pathArr.optInt(idx) }
        val bounds = Box(
            obj.optInt("l", 0),
            obj.optInt("t", 0),
            obj.optInt("r", 0),
            obj.optInt("b", 0)
        )
        return VisibleBlock(
            fields = fields,
            children = children,
            viewId = id,
            list = obj.optBoolean("list", false),
            item = obj.optBoolean("item", false),
            interactive = obj.optBoolean("interactive", false),
            top = bounds.top,
            path = path,
            bounds = bounds,
            enabled = obj.optBoolean("enabled", true)
        )
    }
}
