package com.kozen.yuna

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import android.util.Log

class HceService : HostApduService() {

    companion object {
        private const val TAG = "HceService"
        private const val STATUS_SUCCESS = "9000"
        private const val STATUS_FAILED = "6F00"

        // 预设的NDEF数据
        var ndefData: ByteArray? = null
    }

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        Log.d(TAG, "收到APDU命令: ${bytesToHex(commandApdu)}")

        // 解析SELECT AID命令
        if (commandApdu.size >= 4) {
            val cla = commandApdu[0].toInt() and 0xFF
            val ins = commandApdu[1].toInt() and 0xFF
            val p1 = commandApdu[2].toInt() and 0xFF
            val p2 = commandApdu[3].toInt() and 0xFF

            if (cla == 0x00 && ins == 0xA4) {
                // SELECT命令
                return handleSelectCommand()
            } else if (cla == 0x00 && ins == 0xB0) {
                // READ BINARY命令 - 读取NDEF数据
                return handleReadBinary()
            }
        }

        return hexStringToByteArray(STATUS_FAILED)
    }

    private fun handleSelectCommand(): ByteArray {
        // 返回成功，表示选择的应用存在
        return hexStringToByteArray(STATUS_SUCCESS)
    }

    private fun handleReadBinary(): ByteArray {
        // 返回NDEF数据
        val data = ndefData ?: byteArrayOf()
        val result = ByteArray(data.size + 2)
        System.arraycopy(data, 0, result, 0, data.size)
        // 添加状态码
        result[data.size] = 0x90.toByte()
        result[data.size + 1] = 0x00.toByte()
        return result
    }

    override fun onDeactivated(reason: Int) {
        Log.d(TAG, "HCE服务停用: reason=$reason")
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = "0123456789ABCDEF"[v shr 4]
            hexChars[i * 2 + 1] = "0123456789ABCDEF"[v and 0x0F]
        }
        return String(hexChars)
    }

    private fun hexStringToByteArray(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(hex[i], 16) shl 4) +
                    Character.digit(hex[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }
}