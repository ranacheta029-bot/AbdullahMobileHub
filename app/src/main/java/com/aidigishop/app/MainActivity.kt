package com.aidigishop.app

import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.UUID
import androidx.activity.compose.rememberLauncherForActivityResult
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Screenshot aur recent-apps preview band
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val db = AppDatabase.get(applicationContext)
        ActionGuard.init(applicationContext)
        LocalBackupScheduler.schedule(applicationContext)
        LocalReminderScheduler.schedule(applicationContext)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4102)
        }
        setContent {
            AppRoot(db)
        }
    }
}

@Composable
fun AppRoot(db: AppDatabase) {
    val pins = remember { PinService(db.securityDao(), db.activityDao(), db.alertDao()) }
    var setUp by remember { mutableStateOf<Boolean?>(null) }
    var role by remember { mutableStateOf<Role?>(null) }
    var screen by remember { mutableStateOf("home") }
    var khataCustomerId by remember { mutableStateOf<Long?>(null) }
    var recovering by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { setUp = pins.isSetUp() }

    var lastActivity by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var globalCalculator by remember { mutableStateOf(false) }
    var darkTheme by remember { mutableStateOf(false) }
    var urduMode by remember { mutableStateOf(false) }
    var wallpaper by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    val appContext = LocalContext.current
    LaunchedEffect(Unit) {
        val savedWallpaper = db.settingsDao().get("wallpaper_uri")
        wallpaper = savedWallpaper?.takeIf { it.isNotBlank() }?.let { raw -> withContext(Dispatchers.IO) { decodeWallpaper(appContext, android.net.Uri.parse(raw)) } }
        darkTheme = db.settingsDao().get("dark_mode") == "true"
        urduMode = db.settingsDao().get("language") == "Urdu"
        val currency = db.settingsDao().get("currency") ?: "PKR"
        val rate = db.settingsDao().get("usd_rate")?.toDoubleOrNull() ?: 280.0
        Money.configureCurrency(currency, rate)
    }
    LaunchedEffect(role, lastActivity) {
        if (role != null) {
            delay(10 * 60 * 1000L)
            if (System.currentTimeMillis() - lastActivity >= 10 * 60 * 1000L) {
                role = null
                screen = "home"
            }
        }
    }
    val current = role
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
    CompositionLocalProvider(LocalLayoutDirection provides if (urduMode) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalAppLanguage provides if (urduMode) "Urdu" else "English") {
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent()
                lastActivity = System.currentTimeMillis()
            }
        }
    }) {
        wallpaper?.let { image ->
            Image(bitmap=image.asImageBitmap(), contentDescription="App wallpaper", contentScale=ContentScale.Crop, modifier=Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha=0.72f)))
        }
        when {
            setUp == null -> Box(Modifier.fillMaxSize()) {}
            setUp == false -> SetupScreen(pins) { role = Role.OWNER; setUp = true }
            recovering -> RecoveryScreen(pins) { recovering = false }
            current == null -> LockScreen(pins, onLogin = { role = it; lastActivity=System.currentTimeMillis() }, onRecovery = { recovering = true })
            current == Role.EMPLOYEE && screen !in setOf("home", "more") && !appContext.getSharedPreferences("aidigishop_employee_access", android.content.Context.MODE_PRIVATE).getBoolean("allow_$screen", screen in setOf("sale","khata")) -> PermissionDeniedScreen { screen = "home" }
            screen == "sale" -> SaleScreen(db, current, pins) { screen = "home" }
            screen == "product" -> AddProductScreen(db) { screen = "home" }
            screen == "khata" -> KhataScreen(db, current, initialCustomerId = khataCustomerId) { screen = "home"; khataCustomerId = null }
            screen == "attendance" -> AttendanceSalaryScreen(db) { screen = "home" }
            screen == "expense" -> ExpenseProfitScreen(db) { screen = "home" }
            screen == "stock" -> StockListScreen(db) { screen = "home" }
            screen == "load" -> LoadWalletBankScreen(db) { screen = "home" }
            screen == "repair" -> RepairUsedScreen(db) { screen = "home" }
            screen == "settings" -> if (current == Role.OWNER) SettingsScreen(db, current, onDarkModeChanged = { darkTheme = it }, onLanguageChanged = { urduMode = it == "Urdu" }, onWallpaperChanged = { raw -> wallpaper = raw?.let { uri -> decodeWallpaper(appContext, android.net.Uri.parse(uri)) } }) { screen = "home" } else ComingSoonScreen { screen = "home" }
            screen == "voice" -> VoiceSearchScreen(db, onOpenCustomer = { id -> khataCustomerId = id; screen = "khata" }) { screen = "home" }
            screen == "reports" -> ReportsScreen(db) { screen = "home" }
            screen == "cash" -> if (current == Role.OWNER) CashDrawerScreen(db, current) { screen = "more" } else ComingSoonScreen { screen = "more" }
            screen == "purchases" -> PurchaseSupplierScreen(db) { screen = "more" }
            screen == "installments" -> InstallmentsScreen(db) { screen = "more" }
            screen == "returns" -> ReturnsWarrantyScreen(db) { screen = "more" }
            screen == "rack" -> RackMapScreen(db) { screen = "more" }
            screen == "grand" -> GrandTotalScreen(db) { screen = "more" }
            screen == "orders" -> OfflineOrdersScreen(db) { screen = "more" }
            screen == "custom" -> CustomRegistersScreen(db) { screen = "more" }
            screen == "coowner" -> if (current == Role.OWNER) CoOwnerScreen(pins) { screen = "more" } else ComingSoonScreen { screen = "more" }
            screen == "activity" -> ActivityLogScreen(db) { screen = "more" }
            screen == "analytics" -> AnalyticsScreen(db) { screen = "more" }
            screen == "alerts" -> ShopAlertsScreen(db) { screen = "more" }
            screen == "more" -> MoreMenuScreen(current!!, { screen = "home" }) { screen = it }
            screen == "ai" -> OfflineAssistantScreen(db) { screen = "more" }
            screen == "fault" -> FaultCheckScreen { screen = "more" }
            screen == "coming" -> ComingSoonScreen { screen = "more" }
            else -> HomeScreen(
                db, current!!,
                onSale = { screen = "sale" },
                onProduct = { screen = "product" },
                onKhata = { screen = "khata" },
                onLock = { role = null; screen = "home" },
                onFeature = { screen = it }
            )
        }
        if (current != null) {
            FloatingActionButton(onClick={globalCalculator=true},modifier=Modifier.align(Alignment.BottomEnd).padding(16.dp)) { LocalizedText("CALC") }
        }
        if (globalCalculator) CalculatorDialog { globalCalculator=false }
    }
    }
    }
}

@Composable
fun PermissionDeniedScreen(back: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center) {
        LocalizedText("ACCESS DENIED", fontSize=22.sp)
        LocalizedText("Owner ne is module ki permission nahi di.")
        Button(onClick=back) { LocalizedText("Back") }
    }
}

@Composable
fun FaultCheckScreen(onBack: () -> Unit) {
    var brand by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var fault by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        LocalizedText("MOBILE FAULT CHECK", fontSize=22.sp)
        LocalizedText("Ye guided symptom checklist hai; hardware diagnostic scan nahi.")
        OutlinedTextField(brand,{brand=it},label={LocalizedText("Brand")})
        OutlinedTextField(model,{model=it},label={LocalizedText("Model")})
        OutlinedTextField(fault,{fault=it},label={LocalizedText("Fault / symptom")})
        Button(onClick={result=when {
            fault.contains("charge",true) -> "Charging port, cable, adapter, battery ya charging IC technician se test karwayein. Estimated cost model/part ke baghair reliable nahi."
            fault.contains("display",true)||fault.contains("screen",true) -> "Display connector, panel ya backlight check karwayein. Exact cost model aur part quality par depend karegi."
            fault.contains("battery",true) -> "Battery health, connector aur charging circuit test karwayein."
            fault.contains("speaker",true)||fault.contains("sound",true) -> "Speaker mesh, flex, audio IC aur settings check karwayein."
            else -> "Symptom clear nahi. Technician se board-level diagnosis karwayein; guess par part replace na karein."
        }}) { LocalizedText("CHECK FAULT") }
        LocalizedText(result)
        TextButton(onClick=onBack){LocalizedText("Back")}
    }
}
@Composable fun ComingSoonScreen(back: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        LocalizedText("MORE MODULE"); LocalizedText("Is module ka complete database workflow aur validation abhi implement nahi hua.")
        TextButton(onClick=back){LocalizedText("Back")}
    }
}

// Keypad: 0 se 9, DEL, OK. OK sirf 4 digit hone par chalega.
@Composable
fun PinPad(pin: String, enabled: Boolean, maxLength: Int = 4, acceptedLengths: Set<Int> = setOf(maxLength), onChange: (String) -> Unit, onOk: () -> Unit) {
    LocalizedText("●".repeat(pin.length) + "○".repeat((maxLength - pin.length).coerceAtLeast(0)), fontSize = 28.sp)
    Spacer(Modifier.height(8.dp))
    val keys = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("DEL", "0", "OK")
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        keys.forEach { row ->
            Row {
                row.forEach { k ->
                    Button(
                        onClick = {
                            when {
                                k == "DEL" -> onChange(pin.dropLast(1))
                                k == "OK" -> { if (pin.length in acceptedLengths) onOk() }
                                pin.length < maxLength -> onChange(pin + k)
                                else -> {}
                            }
                        },
                        enabled = enabled,
                        modifier = Modifier.padding(6.dp).width(80.dp)
                    ) { LocalizedText(k) }
                }
            }
        }
    }
}

@Composable
fun SetupScreen(pins: PinService, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(0) }   // 0,1 owner | 2,3 employee | 4 recovery code
    var ownerPin by remember { mutableStateOf("") }
    var empPin by remember { mutableStateOf("") }
    var entry by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ownerLength by remember { mutableIntStateOf(6) }
    var employeeLength by remember { mutableIntStateOf(4) }
    val titles = listOf("Owner ka naya PIN banao ($ownerLength digit)", "Owner PIN dobara likho", "Employee ka PIN banao ($employeeLength digit)", "Employee PIN dobara likho")

    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (step < 4) {
            LocalizedText("Pehli dafa setup", fontSize = 22.sp)
            if (step == 0) Row { listOf(6, 8).forEach { n -> FilterChip(selected=ownerLength==n,onClick={ownerLength=n;entry=""},label={LocalizedText("Owner $n digit")}) } }
            if (step == 2) Row { listOf(4, 6).forEach { n -> FilterChip(selected=employeeLength==n,onClick={employeeLength=n;entry=""},label={LocalizedText("Employee $n digit")}) } }
            LocalizedText(titles[step])
            Spacer(Modifier.height(12.dp))
            PinPad(entry, enabled = !busy, maxLength = if (step < 2) ownerLength else employeeLength, onChange = { entry = it; msg = "" }, onOk = {
                when (step) {
                    0 -> { ownerPin = entry; entry = ""; step = 1 }
                    1 -> if (entry == ownerPin) {
                        entry = ""; step = 2
                    } else {
                        msg = "PIN match nahi hua, dobara shuru karo"; entry = ""; ownerPin = ""; step = 0
                    }
                    2 -> if (entry == ownerPin) {
                        msg = "Employee PIN owner jaisa nahi ho sakta"; entry = ""
                    } else {
                        empPin = entry; entry = ""; step = 3
                    }
                    else -> if (entry == empPin) {
                        busy = true
                        ActionGuard.launch(scope, "MainActivity.kt:1") {
                            code = pins.setup(ownerPin, empPin, ownerLength, employeeLength)
                            step = 4
                            busy = false
                        }
                    } else {
                        msg = "Employee PIN match nahi hua, dobara do"; entry = ""; empPin = ""; step = 2
                    }
                }
            })
            LocalizedText(msg, color = MaterialTheme.colorScheme.error)
        } else {
            LocalizedText("Recovery Code abhi likh lo. Ye dobara nahi dikhega:")
            Spacer(Modifier.height(8.dp))
            LocalizedText(code, fontSize = 22.sp)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onDone) { LocalizedText("Maine likh liya") }
        }
    }
}

@Composable
fun LockScreen(pins: PinService, onLogin: (Role) -> Unit, onRecovery: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val biometricEnabled = remember { BiometricVault.isEnabled(context) }

    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LocalizedText("AiDigiShop - PIN dalo", fontSize = 24.sp)
        Spacer(Modifier.height(12.dp))
        PinPad(pin, enabled = !busy, maxLength = 8, acceptedLengths = setOf(4,6,8), onChange = { pin = it; msg = "" }, onOk = {
            busy = true
            scope.launch {
                when (val r = pins.login(pin)) {
                    is LoginResult.Ok -> onLogin(r.role)
                    is LoginResult.Wrong -> msg = "Galat PIN. ${r.attemptsLeft} koshish baki hain"
                    is LoginResult.Locked -> msg = "Zyada galat koshish. ${r.seconds} second baad phir try karo"
                }
                pin = ""
                busy = false
            }
        })
        LocalizedText(msg, color = MaterialTheme.colorScheme.error)
        if (biometricEnabled && activity != null && BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS) {
            OutlinedButton(onClick = {
                val cipher = BiometricVault.newUnlockCipher(context)
                if (cipher == null) {
                    msg = "Biometric login dobara enable karein (Settings se)"
                } else {
                    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            super.onAuthenticationSucceeded(result)
                            val unlocked = result.cryptoObject?.cipher
                            if (unlocked != null && BiometricVault.verify(unlocked, context)) {
                                onLogin(Role.OWNER)
                            } else {
                                msg = "Biometric verify nahi hua. PIN use karein."
                            }
                        }
                    })
                    val info = BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Owner biometric login")
                        .setSubtitle("Fingerprint ya Face se Owner account kholein")
                        .setNegativeButtonText("PIN use karein")
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .build()
                    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
                }
            }) { LocalizedText("Owner Fingerprint / Face Login") }
        }
        TextButton(onClick = onRecovery) { LocalizedText("PIN bhool gaye? Recovery Code se kholo") }
    }
}

@Composable
fun RecoveryScreen(pins: PinService, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var newCode by remember { mutableStateOf<String?>(null) }
    var recoveryPinLength by remember { mutableIntStateOf(6) }
    var msg by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val shown = newCode
        if (shown == null) {
            LocalizedText("Recovery Code se PIN reset", fontSize = 22.sp)
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { LocalizedText("Recovery Code") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            LocalizedText("Naya owner PIN banao")
            Row { listOf(6,8).forEach { n -> FilterChip(selected=recoveryPinLength==n,onClick={recoveryPinLength=n;pin=""},label={LocalizedText("$n digit")}) } }
            PinPad(pin, enabled = true, maxLength = recoveryPinLength, onChange = { pin = it; msg = "" }, onOk = {
                ActionGuard.launch(scope, "MainActivity.kt:3") {
                    val r = pins.recover(code, pin)
                    if (r == null) {
                        msg = "Recovery Code galat hai, ya PIN employee wale jaisa hai"
                        pin = ""
                    } else {
                        newCode = r
                    }
                }
            })
            LocalizedText(msg, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onDone) { LocalizedText("Wapas") }
        } else {
            LocalizedText("Naya Recovery Code abhi likh lo (purana ab kaam nahi karega):")
            Spacer(Modifier.height(8.dp))
            LocalizedText(shown, fontSize = 22.sp)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onDone) { LocalizedText("Maine likh liya") }
        }
    }
}

@Composable
fun HomeScreen(db: AppDatabase, role: Role, onSale: () -> Unit, onProduct: () -> Unit, onKhata: () -> Unit, onLock: () -> Unit, onFeature: (String) -> Unit) {
    val scope= rememberCoroutineScope()
    val context = LocalContext.current
    val accessPrefs = context.getSharedPreferences("aidigishop_employee_access", android.content.Context.MODE_PRIVATE)
    val showSales = role != Role.EMPLOYEE || accessPrefs.getBoolean("allow_sale", true)
    val showKhata = role != Role.EMPLOYEE || accessPrefs.getBoolean("allow_khata", true)
    val showStock = role != Role.EMPLOYEE || accessPrefs.getBoolean("allow_stock", false)
    var desktop by remember { mutableStateOf(false) }
    var todaySales by remember { mutableLongStateOf(0L) }; var monthSales by remember { mutableLongStateOf(0L) }
    var stockItems by remember { mutableIntStateOf(0) }; var lowStockItems by remember { mutableIntStateOf(0) }
    var customerDue by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        desktop=db.settingsDao().get("desktop_view")=="true"
        val today=DateKeys.today(); val month=DateKeys.thisMonth()
        todaySales=db.saleDao().revenueFor(today)
        monthSales=db.saleDao().revenueFor(month)
        val stock=db.productDao().allProducts(); stockItems=stock.sumOf { it.stock }; val threshold=(db.settingsDao().get("low_stock_threshold")?.toIntOrNull()?:2)
        lowStockItems=stock.count { it.stock<=threshold }
        customerDue=db.customerDao().all().sumOf { c->db.khataDao().balance(c.id).coerceAtLeast(0L) }
    }
    val actions= listOf(
        "Sale" to onSale, "Khata" to onKhata, "Stock" to {onFeature("stock")},
        "Attendance + Salary" to {onFeature("attendance")}, "Expense + Profit" to {onFeature("expense")},
        "Load / Wallet / Bank" to {onFeature("load")}, "Repair + Used Phone" to {onFeature("repair")},
        "Reports" to {onFeature("reports")}, "Settings" to {onFeature("settings")}, "MORE" to {onFeature("more")}
    )
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            LocalizedText("AiDigiShop",fontSize=25.sp)
            Row {
                TextButton(onClick={desktop=false;ActionGuard.launch(scope, "MainActivity.kt:4") { db.settingsDao().put(AppSetting(key="desktop_view",value="false")) }}) { LocalizedText("Mobile View") }
                TextButton(onClick={desktop=true;ActionGuard.launch(scope, "MainActivity.kt:5") { db.settingsDao().put(AppSetting(key="desktop_view",value="true")) }}) { LocalizedText("Desktop View") }
            }
        }
        LocalizedText(when(role) { Role.OWNER -> "Owner Mode"; Role.CO_OWNER -> "Co-owner Mode"; Role.EMPLOYEE -> "Employee Mode" })
        if(desktop) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(220.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    actions.forEach { (label,action) ->
                        if((role!=Role.EMPLOYEE && (role==Role.OWNER || label!="Settings")) || (label=="Sale" && showSales) || (label=="Khata" && showKhata)) {
                            OutlinedButton(onClick=action,modifier=Modifier.fillMaxWidth().padding(vertical=2.dp)){LocalizedText(label)}
                        }
                    }
                    if(role==Role.EMPLOYEE) OutlinedButton(onClick={onFeature("more")},modifier=Modifier.fillMaxWidth()){LocalizedText("MORE")}
                    if(role!=Role.EMPLOYEE) OutlinedButton(onClick=onProduct,modifier=Modifier.fillMaxWidth()){LocalizedText("Product Add")}
                    OutlinedButton(onClick=onLock,modifier=Modifier.fillMaxWidth()){LocalizedText("Lock")}
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    LocalizedText("Business Dashboard",fontSize=22.sp)
                    LocalizedText("Quick access to sales, stock, staff, expenses and records.")
                    if(showSales) { LocalizedText("Today's Sales: ${Money.show(todaySales)}"); LocalizedText("This Month Sales: ${Money.show(monthSales)}") }
                    if(showStock) LocalizedText("Units in Stock: $stockItems | Low-stock products: $lowStockItems")
                    if(showKhata) LocalizedText("Customer outstanding: ${Money.show(customerDue)}")
                    if(showSales) Button(onClick=onSale,modifier=Modifier.fillMaxWidth()){LocalizedText("NEW SALE")}
                    if(role!=Role.EMPLOYEE) Button(onClick=onProduct,modifier=Modifier.fillMaxWidth()){LocalizedText("ADD PRODUCT")}
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                if(showSales) LocalizedText("Today Sales: ${Money.show(todaySales)} | Month: ${Money.show(monthSales)}")
                if(showStock) LocalizedText("Stock units: $stockItems | Low stock items: $lowStockItems")
                if(showKhata) LocalizedText("Customer outstanding: ${Money.show(customerDue)}")
                if(showSales) Button(onClick=onSale,modifier=Modifier.fillMaxWidth()){LocalizedText("SALE / CASHIER")}
                if(showKhata) Button(onClick=onKhata,modifier=Modifier.fillMaxWidth()){LocalizedText("KHATA / UDHAAR")}
                if(role!=Role.EMPLOYEE) {
                    Button(onClick=onProduct,modifier=Modifier.fillMaxWidth()){LocalizedText("PRODUCT ADD")}
                    actions.drop(2).filter { role==Role.OWNER || it.first!="Settings" }.forEach { (label,action) -> Button(onClick=action,modifier=Modifier.fillMaxWidth()){LocalizedText(label)} }
                } else {
                    Button(onClick={onFeature("more")},modifier=Modifier.fillMaxWidth()){LocalizedText("MORE")}
                }
                OutlinedButton(onClick=onLock,modifier=Modifier.fillMaxWidth()){LocalizedText("LOCK")}
            }
        }
    }
}

@Composable
fun AddProductScreen(db: AppDatabase, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Mobile") }
    var rack by remember { mutableStateOf("") }
    var buy by remember { mutableStateOf("") }
    var sale by remember { mutableStateOf("") }
    var stock by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)
    val context = LocalContext.current
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.trim()?.removePrefix("PRODUCT:")?.takeIf { it.isNotBlank() }?.let { code = it }
    }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        LocalizedText("PRODUCT ADD", fontSize = 22.sp)
        OutlinedTextField(value = name, onValueChange = { name = it },
            label = { LocalizedText("Naam") }, singleLine = true)
        OutlinedTextField(value = code, onValueChange = { code = it.trim() },
            label = { LocalizedText("Code / Barcode / QR value") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                code = "ADS-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"
            }) { LocalizedText("AUTO GENERATE CODE") }
            OutlinedButton(onClick = {
                val options = ScanOptions().apply {
                    setPrompt("Existing product barcode ya QR scan karein")
                    setBeepEnabled(true)
                    setOrientationLocked(false)
                    setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
                }
                scanLauncher.launch(options)
            }) { LocalizedText("SCAN") }
        }
        if (code.isNotBlank()) {
            RepairQrImage("PRODUCT:$code")
            LocalizedText("QR label preview: $code")
            OutlinedButton(onClick = { printProductQrLabel(context, name.ifBlank { "Product" }, code) }) {
                LocalizedText("PRINT QR LABEL")
            }
        }
        OutlinedTextField(value = category, onValueChange = { category = it },
            label = { LocalizedText("Category (Mobile, Cover, Charger...)") }, singleLine = true)
        OutlinedTextField(value = rack, onValueChange = { rack = it },
            label = { LocalizedText("Rack (A1, B2...)") }, singleLine = true)
        OutlinedTextField(value = buy, onValueChange = { buy = it },
            label = { LocalizedText("Kharid price (Rs)") }, singleLine = true, keyboardOptions = numbers)
        OutlinedTextField(value = sale, onValueChange = { sale = it },
            label = { LocalizedText("Bechne ki price (Rs)") }, singleLine = true, keyboardOptions = numbers)
        OutlinedTextField(value = stock, onValueChange = { stock = it },
            label = { LocalizedText("Stock") }, singleLine = true, keyboardOptions = numbers)
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            val b = Money.fromRupees(buy)
            val s = Money.fromRupees(sale)
            val st = stock.toIntOrNull()
            if (name.isBlank() || code.isBlank()) {
                msg = "Naam aur code lazmi hain"
            } else if (b == null || s == null || st == null || st < 0) {
                msg = "Price ya stock galat hai"
            } else if (s < b) {
                msg = "Bechne ki price kharid se kam nahi ho sakti"
            } else {
                ActionGuard.launch(scope, "MainActivity.kt:6") {
                    try {
                        db.productDao().insert(
                            Product(
                                name = name.trim(), code = code.trim(), category = category.trim(),
                                rack = rack.trim(), buyPrice = b, salePrice = s, stock = st
                            )
                        )
                        db.activityDao().add(ActivityLog(role="OWNER",action="PRODUCT_ADD",detail="$name ($code) stock $st",createdAt=System.currentTimeMillis()))
                        msg = "Product save ho gaya"
                        name = ""; code = ""; buy = ""; sale = ""; stock = ""
                    } catch (e: Exception) {
                        msg = "Ye code pehle se maujood hai"
                    }
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { LocalizedText("SAVE") }
        LocalizedText(msg)
        TextButton(onClick = onBack) { LocalizedText("Wapas") }
    }
}



// Gallery image ko chhota karke decode karte hain: bari photo se memory aur UI jank nahi hota.
fun decodeWallpaper(context: android.content.Context, uri: android.net.Uri, maxSide: Int = 1440): android.graphics.Bitmap? = runCatching {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()
