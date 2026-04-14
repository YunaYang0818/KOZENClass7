package com.kozen.yuna

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.kozen.financial.engine.FinancialEngine
import com.kozen.financial.cardreader.ICheckCardListener
import com.kozen.financial.constant.ConstantCardReader
import com.kozen.financial.constant.ConstantSecurity
import java.nio.charset.StandardCharsets

class MainActivity : AppCompatActivity() {

    private lateinit var btnInitSDK: Button
    private lateinit var btnInjectKey: Button
    private lateinit var btnCheckContact: Button
    private lateinit var btnCheckContactless: Button
    private lateinit var btnCheckMagnetic: Button
    private lateinit var btnInputPin: Button
    private lateinit var btnHCEWrite: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvResult: TextView
    private lateinit var pinInputLayout: LinearLayout
    private lateinit var etPinDisplay: EditText

    private var isSDKInitialized = false
    private var isKeyInjected = false
    private var detectedPan: String? = null
    private var presetPan = "1234567890123458"

    private var currentPin = StringBuilder()

    companion object {
        private const val TAG = "KozenDemo"
        private const val PERMISSION_REQUEST_CODE = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        requestPermissions()
        setupCustomPinpad()
    }

    private fun initViews() {
        btnInitSDK = findViewById(R.id.btn_init_sdk)
        btnInjectKey = findViewById(R.id.btn_inject_key)
        btnCheckContact = findViewById(R.id.btn_contact_card)
        btnCheckContactless = findViewById(R.id.btn_contactless_card)
        btnCheckMagnetic = findViewById(R.id.btn_magnetic_card)
        btnInputPin = findViewById(R.id.btn_input_pin)
        btnHCEWrite = findViewById(R.id.btn_hce_write)
        tvStatus = findViewById(R.id.tv_status)
        tvResult = findViewById(R.id.tv_result)
        pinInputLayout = findViewById(R.id.pin_input_layout)
        etPinDisplay = findViewById(R.id.et_pin_display)

        btnInitSDK.setOnClickListener { initSDK() }
        btnInjectKey.setOnClickListener { injectTestKey() }
        btnCheckContact.setOnClickListener { detectContactCard() }
        btnCheckContactless.setOnClickListener { detectContactlessCard() }
        btnCheckMagnetic.setOnClickListener { detectMagneticCard() }
        btnInputPin.setOnClickListener { showPinInputDialog() }
        btnHCEWrite.setOnClickListener { writeHCE() }

        btnInjectKey.isEnabled = false
        btnCheckContact.isEnabled = false
        btnCheckContactless.isEnabled = false
        btnCheckMagnetic.isEnabled = false
        btnInputPin.isEnabled = false
        btnHCEWrite.isEnabled = false
    }

    private fun requestPermissions() {
        val permissions = arrayOf(
            Manifest.permission.NFC
        )
        val needPermissions = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needPermissions.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needPermissions.toTypedArray(), PERMISSION_REQUEST_CODE)
        }
    }

    // ==================== SDK初始化 ====================
    private fun initSDK() {
        updateStatus("Initializing SDK...")

        FinancialEngine.init(applicationContext) { result, errorMsg ->
            runOnUiThread {
                if (result == 0) {
                    isSDKInitialized = true
                    btnInjectKey.isEnabled = true
                    updateStatus("SDK initialization successful. \nPlease click \"Inject Key\".")
                    Toast.makeText(this@MainActivity, "SDK initialization successful", Toast.LENGTH_SHORT).show()
                } else {
                    updateStatus("SDK initialization fail: $errorMsg")
                    Toast.makeText(this@MainActivity, "SDK initialization fail $errorMsg", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ==================== 密钥注入 ====================
    private fun injectTestKey() {
        updateStatus("Injecting test key...")

        val securityManager = FinancialEngine.getSecurityManager()
        if (securityManager == null) {
            updateStatus("Failed to retrieve SecurityManager")
            return
        }

        val testKey = hexStringToByteArray("0123456789ABCDEF0123456789ABCDEF")
        val testKsn = hexStringToByteArray("FFFF9876543210E00001")

        // 方案1：尝试写入DUKPT密钥（索引1）
        var result = securityManager.writeKeyDukpt(1, testKey, testKsn, null)

        if (result != 0) {
            // 方案2：尝试写入MK/SK密钥
            updateStatus("DUKPT inject failed($result)，please try with MK/SK...")

            result = securityManager.writeKeyMKSK(
                ConstantSecurity.PED_TMK,  // 源密钥类型
                1,                          // 源密钥索引
                ConstantSecurity.PED_TPK,   // 目标密钥类型
                ConstantSecurity.ENCRYPTION_ALGORITHM_TDES,  // 算法
                1,                          // 目标索引
                testKey,                    // 密钥值
                null                        // KCV
            )
        }

        runOnUiThread {
            if (result == 0) {
                isKeyInjected = true
                btnCheckContact.isEnabled = true
                btnCheckContactless.isEnabled = true
                btnCheckMagnetic.isEnabled = true
                btnInputPin.isEnabled = true
                btnHCEWrite.isEnabled = true
                updateStatus("Key injection successful! Please begin card testing.")
                tvResult.text = "Key injection successful\n" + "Test key has been written to index 1"
                Toast.makeText(this, "Key injection successful", Toast.LENGTH_SHORT).show()
            } else {
                updateStatus("Key injection failed，error code: $result")
                tvResult.text = buildString {
                    append("error code: $result\n\n")
                }

                // 即使密钥注入失败，也启用按钮用于测试（模拟模式）
                btnCheckContact.isEnabled = true
                btnCheckContactless.isEnabled = true
                btnCheckMagnetic.isEnabled = true
                btnInputPin.isEnabled = true
                btnHCEWrite.isEnabled = true
            }
        }
    }

    // ==================== 接触式卡片检测 ====================
    private fun detectContactCard() {
        if (!isSDKInitialized) {
            Toast.makeText(this, "", Toast.LENGTH_SHORT).show()
            return
        }

        updateStatus("To detect contact cards, please insert the IC card....")
        tvResult.text = "Please initialize the SDK first."

        val cardReaderManager = FinancialEngine.getCardReaderManager()
        if (cardReaderManager == null) {
            updateStatus("Failed to retrieve CardReaderManager")
            return
        }

        val result = cardReaderManager.checkCard(
            ConstantCardReader.CardType.CONTACT, 30,
            object : ICheckCardListener {
                override fun findContactCard(info: Bundle?) {
                    runOnUiThread {
                        updateStatus("Contact card detected")
                        detectedPan = presetPan
                        tvResult.text = "Contact card detected\n test PAN: $presetPan"
                        cardReaderManager.stopCheck()
                    }
                }
                override fun findMagstripeCard(info: Bundle?) { findMagstripeCardHandler(info) }
                override fun findContactlessCard(info: Bundle?) {}
                override fun findFelicaCard(info: Bundle?) {}
                override fun onError(code: Int, message: String?) {
                    runOnUiThread { updateStatus("error: $message") }
                }
                override fun onTimeout() {
                    runOnUiThread {
                        updateStatus("Contact card detection timeout")
                        tvResult.text = "No contact card detected"
                    }
                }
            }
        )

        if (result != 0) {
            updateStatus("Contact card activation failed: $result")
        }
    }

    // ==================== 非接卡片检测 ====================
    private fun detectContactlessCard() {
        if (!isSDKInitialized) {
            Toast.makeText(this, "Please init the SDK first", Toast.LENGTH_SHORT).show()
            return
        }

        updateStatus("Please place the contactless card close to the sensor area....")
        tvResult.text = ""

        val cardReaderManager = FinancialEngine.getCardReaderManager()
        if (cardReaderManager == null) {
            updateStatus("Get CardReaderManager fail")
            return
        }

        Thread {
            try {
                cardReaderManager.powerOff(ConstantCardReader.CardType.ALL)
                Thread.sleep(200)

                val powerResult = cardReaderManager.powerOn(ConstantCardReader.CardType.CONTACTLESS)
                if (powerResult != 0) {
                    runOnUiThread { updateStatus("power-on failure: $powerResult") }
                    return@Thread
                }
                Thread.sleep(300)

                val bundle = Bundle()
                val result = cardReaderManager.detectContactlessCard("A,B", bundle)

                runOnUiThread {
                    if (result == 0) {
                        updateStatus("Contactless card detected")
                        detectedPan = presetPan
                        tvResult.text = "Contactless card detected\nPAN: $presetPan"
                    } else {
                        updateStatus("No Contactless card detected: $result")
                        tvResult.text = "No Contactless card detected\nerror code: $result"
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Abnormal detection", e)
                runOnUiThread { updateStatus("Abnormal detection: ${e.message}") }
            }
        }.start()
    }

    // ==================== 磁条卡检测 ====================
    private fun detectMagneticCard() {
        if (!isSDKInitialized) {
            Toast.makeText(this, "Please Init the SDK first", Toast.LENGTH_SHORT).show()
            return
        }

        updateStatus("Please Swipe the card...")
        tvResult.text = ""

        val cardReaderManager = FinancialEngine.getCardReaderManager()
        if (cardReaderManager == null) {
            updateStatus("Get CardReaderManager fail")
            return
        }

        val result = cardReaderManager.checkCard(
            ConstantCardReader.CardType.MAGNETIC, 30000,
            object : ICheckCardListener {
                override fun findMagstripeCard(info: Bundle?) {
                    runOnUiThread { findMagstripeCardHandler(info) }
                }
                override fun findContactCard(info: Bundle?) {}
                override fun findContactlessCard(info: Bundle?) {}
                override fun findFelicaCard(info: Bundle?) {}
                override fun onError(code: Int, message: String?) {
                    runOnUiThread { updateStatus("Magnetic stripe card error: $message") }
                }
                override fun onTimeout() {
                    runOnUiThread {
                        updateStatus("Magnetic stripe card timeout")
                        tvResult.text = "No magnetic stripe card detected"
                    }
                }
            }
        )

        if (result != 0) {
            updateStatus("Magnetic stripe card detection failed.: $result")
        }
    }

    private fun findMagstripeCardHandler(info: Bundle?) {
        if (info != null) {
            val track2 = info.getString(ConstantCardReader.TRACK2, "")
            val pan = extractPanFromTrack2(track2)
            if (pan != null) {
                detectedPan = pan
                tvResult.text = "Magnetic stripe card detected\nPAN: $pan"
            } else {
                detectedPan = presetPan
                tvResult.text = "Magnetic stripe card detected\nPAN: $presetPan"
            }
            updateStatus("Magnetic stripe card detected")
        }
    }

    private fun extractPanFromTrack2(track2: String): String? {
        if (track2.isEmpty()) return null
        return try {
            val panPart = track2.split("=", "D", "?").firstOrNull()
            if (!panPart.isNullOrEmpty() && panPart.length in 13..19 && panPart.all { it.isDigit() }) {
                panPart
            } else null
        } catch (e: Exception) { null }
    }

    // ==================== 自定义密码键盘 ====================
    private fun setupCustomPinpad() {
        findViewById<Button>(R.id.custom_btn_0).setOnClickListener { appendPinDigit("0") }
        findViewById<Button>(R.id.custom_btn_1).setOnClickListener { appendPinDigit("1") }
        findViewById<Button>(R.id.custom_btn_2).setOnClickListener { appendPinDigit("2") }
        findViewById<Button>(R.id.custom_btn_3).setOnClickListener { appendPinDigit("3") }
        findViewById<Button>(R.id.custom_btn_4).setOnClickListener { appendPinDigit("4") }
        findViewById<Button>(R.id.custom_btn_5).setOnClickListener { appendPinDigit("5") }
        findViewById<Button>(R.id.custom_btn_6).setOnClickListener { appendPinDigit("6") }
        findViewById<Button>(R.id.custom_btn_7).setOnClickListener { appendPinDigit("7") }
        findViewById<Button>(R.id.custom_btn_8).setOnClickListener { appendPinDigit("8") }
        findViewById<Button>(R.id.custom_btn_9).setOnClickListener { appendPinDigit("9") }
        findViewById<Button>(R.id.custom_btn_clear).setOnClickListener {
            if (currentPin.isNotEmpty()) {
                currentPin.deleteCharAt(currentPin.length - 1)
                updatePinDisplay()
            }
        }
        findViewById<Button>(R.id.custom_btn_confirm).setOnClickListener {
            if (currentPin.isNotEmpty()) processPin(currentPin.toString())
            else Toast.makeText(this, "please input PIN", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.custom_btn_cancel).setOnClickListener {
            hidePinInputDialog()
            updateStatus("cancel")
        }
    }

    private fun appendPinDigit(digit: String) {
        if (currentPin.length < 12) {
            currentPin.append(digit)
            updatePinDisplay()
        }
    }

    private fun updatePinDisplay() {
        val display = StringBuilder()
        repeat(currentPin.length) { display.append("●") }
        etPinDisplay.setText(display.toString())
    }

    private fun showPinInputDialog() {
        if (detectedPan.isNullOrEmpty()) {
            Toast.makeText(this, "Please detect the card first", Toast.LENGTH_SHORT).show()
            return
        }
        currentPin.clear()
        updatePinDisplay()
        pinInputLayout.visibility = View.VISIBLE
        updateStatus("Please input PIN...")
    }

    private fun hidePinInputDialog() {
        pinInputLayout.visibility = View.GONE
        currentPin.clear()
        updatePinDisplay()
    }

    private fun processPin(pin: String) {
        updateStatus("PIN being processed...")
        val pan = detectedPan ?: presetPan
        hidePinInputDialog()

        Thread {
            try {
                val securityManager = FinancialEngine.getSecurityManager()
                val pinBlock = buildPinBlock(pin, pan)

                var encryptedPinBlock: ByteArray? = null
                var encryptResult = -1

                if (securityManager != null && isKeyInjected) {
                    val dataOut = ByteArray(1024)
                    encryptResult = securityManager.calcDes(
                        1,
                        ConstantSecurity.PED_CALC_DES_MODE_ECB_ENC,
                        pinBlock,
                        dataOut
                    )
                    if (encryptResult == 0) encryptedPinBlock = dataOut.copyOf(8)
                }

                val finalResult = encryptResult
                val finalEncrypted = encryptedPinBlock

                runOnUiThread {
                    if (finalResult == 0 && finalEncrypted != null) {
                        updateStatus("PIN encryption successful")
                        tvResult.text = buildString {
                            append("PIN processing complete\n")
                            append("PAN: $pan\n")
                            append("PIN: $pin\n")
                            append("PINBLOCK: ${bytesToHex(finalEncrypted)}\n")
                        }
                    } else {
                        updateStatus("Simulation mode")
                        tvResult.text = buildString {
                            append("Simulation mode\n")
                            append("PAN: $pan\n")
                            append("PIN: $pin\n")
                            append("PINBLOCK: ${bytesToHex(pinBlock)}\n")
                        }
                    }
                    Toast.makeText(this@MainActivity, "PIN: $pin", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "failed", e)
                runOnUiThread {
                    updateStatus("failed: ${e.message}")
                    tvResult.text = "failed: ${e.message}"
                }
            }
        }.start()
    }

    private fun buildPinBlock(pin: String, pan: String): ByteArray {
        val pinLen = pin.length
        var pinPart = "0$pinLen$pin"
        while (pinPart.length < 16) pinPart += "F"
        val panPart = if (pan.length >= 12) pan.takeLast(12) else "000000000000".padStart(12, '0')
        val pinBlockHex = pinPart + panPart
        return hexStringToByteArray(pinBlockHex)
    }

    private fun writeHCE() {
        Toast.makeText(this, "HCE under development", Toast.LENGTH_SHORT).show()
    }


    private fun hexStringToByteArray(hex: String): ByteArray {
        val cleanHex = hex.replace(" ", "")
        val data = ByteArray(cleanHex.length / 2)
        for (i in data.indices) {
            data[i] = ((Character.digit(cleanHex[i * 2], 16) shl 4) +
                    Character.digit(cleanHex[i * 2 + 1], 16)).toByte()
        }
        return data
    }

    private fun bytesToHex(bytes: ByteArray): String {
        return bytes.joinToString("") { "%02X".format(it) }
    }

    private fun updateStatus(message: String) {
        runOnUiThread {
            tvStatus.text = "status: $message"
            Log.d(TAG, message)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            FinancialEngine.getCardReaderManager()?.powerOff(ConstantCardReader.CardType.ALL)
        } catch (e: Exception) { }
    }
}