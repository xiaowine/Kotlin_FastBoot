package org.example

import org.usb4java.*
import java.nio.ByteBuffer
import java.nio.IntBuffer
import kotlin.experimental.or

/**
 * 原生Kotlin实现的Fastboot客户端
 * 支持Android手机和uboot设备的fastboot协议通信
 */
class NativeFastbootClient {

    private val context: Context = Context()
    private var deviceHandle: DeviceHandle? = null
    private var currentDevice: Device? = null

    init {
        initializeLibUsb()
    }

    /**
     * 初始化USB库
     */
    private fun initializeLibUsb() {
        val result = LibUsb.init(context)
        if (result != LibUsb.SUCCESS) {
            throw RuntimeException("无法初始化USB库: ${LibUsb.errorName(result)}")
        }
    }

    /**
     * 检测所有fastboot设备
     */
    fun detectFastbootDevices(): List<FastbootDeviceInfo> {
        val devices = mutableListOf<FastbootDeviceInfo>()
        val deviceList = getUsbDeviceList() ?: return devices

        try {
            deviceList.forEach { device ->
                val descriptor = DeviceDescriptor()
                if (LibUsb.getDeviceDescriptor(device, descriptor) == LibUsb.SUCCESS) {
                    if (testDeviceForFastboot(device)) {
                        createDeviceInfo(device, descriptor)?.let { deviceInfo ->
                            devices.add(deviceInfo)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            System.err.println("设备检测过程中发生错误: ${e.message}")
        } finally {
            LibUsb.freeDeviceList(deviceList, true)
        }

        return devices
    }

    /**
     * 获取USB设备列表
     */
    private fun getUsbDeviceList(): DeviceList? {
        val list = DeviceList()
        val result = LibUsb.getDeviceList(context, list)
        return if (result >= 0) list else {
            System.err.println("无法获取USB设备列表: ${LibUsb.errorName(result)}")
            null
        }
    }

    /**
     * 测试设备是否支持fastboot协议
     */
    private fun testDeviceForFastboot(device: Device): Boolean {
        return withDeviceHandle(device) { handle ->
            val descriptor = DeviceDescriptor()
            LibUsb.getDeviceDescriptor(device, descriptor)

            // 尝试所有可用接口
            (0 until descriptor.bNumConfigurations()).any { interfaceNum ->
                testInterfaceForFastboot(handle, interfaceNum)
            }
        } ?: false
    }

    /**
     * 测试特定接口是否支持fastboot
     */
    private fun testInterfaceForFastboot(handle: DeviceHandle, interfaceNum: Int): Boolean {
        return withClaimedInterface(handle, interfaceNum) {
            val commands = arrayOf("getvar:version")
            commands.any { command ->
                ControlTransferTester().testCommunication(handle, command) ||
                        InterruptTransferTester().testCommunication(handle, command)
            }
        } ?: false
    }

    /**
     * 安全地使用设备句柄
     */
    private fun <T> withDeviceHandle(device: Device, action: (DeviceHandle) -> T): T? {
        val handle = DeviceHandle()
        val result = LibUsb.open(device, handle)

        return if (result == LibUsb.SUCCESS) {
            try {
                action(handle)
            } catch (_: Exception) {
                null
            } finally {
                LibUsb.close(handle)
            }
        } else {
            null
        }
    }

    /**
     * 安全地使用声明的接口
     */
    private fun <T> withClaimedInterface(handle: DeviceHandle, interfaceNum: Int, action: () -> T): T? {
        val claimResult = LibUsb.claimInterface(handle, interfaceNum)
        return if (claimResult == LibUsb.SUCCESS) {
            try {
                action()
            } catch (_: Exception) {
                null
            } finally {
                LibUsb.releaseInterface(handle, interfaceNum)
            }
        } else {
            null
        }
    }

    /**
     * 创建设备信息对象
     */
    private fun createDeviceInfo(device: Device, descriptor: DeviceDescriptor): FastbootDeviceInfo? {
        return withDeviceHandle(device) { handle ->
            val serialNumber = getStringDescriptor(handle, descriptor.iSerialNumber())
            val productName = getStringDescriptor(handle, descriptor.iProduct())
            val vendorId = descriptor.idVendor().toInt() and 0xFFFF
            val productId = descriptor.idProduct().toInt() and 0xFFFF

            FastbootDeviceInfo(
                serialNumber = serialNumber,
                productName = productName,
                vendorId = "%04X".format(vendorId),
                productId = "%04X".format(productId),
                device = device
            )
        }
    }

    /**
     * 获取字符串描述符
     */
    private fun getStringDescriptor(handle: DeviceHandle, index: Byte): String {
        return if (index != 0.toByte()) {
            LibUsb.getStringDescriptor(handle, index) ?: "Unknown"
        } else {
            ""
        }
    }

    /**
     * 连接到指定设备
     */
    fun connectToDevice(deviceInfo: FastbootDeviceInfo): Boolean {
        disconnect()

        return withDeviceHandle(deviceInfo.device) { handle ->
            if (LibUsb.claimInterface(handle, 0) == LibUsb.SUCCESS) {
                deviceHandle = handle
                currentDevice = deviceInfo.device
                println("已连接到设备: ${deviceInfo.serialNumber}")
                true
            } else {
                System.err.println("无法声明接口")
                false
            }
        } ?: false
    }

    /**
     * 断开设备连接
     */
    fun disconnect() {
        deviceHandle?.let { handle ->
            LibUsb.releaseInterface(handle, 0)
            LibUsb.close(handle)
            deviceHandle = null
            currentDevice = null
            println("设备连接已断开")
        }
    }

    /**
     * 发送fastboot命令
     */
    fun sendCommand(command: String): String {
        val handle = deviceHandle ?: throw IllegalStateException("未连接到设备")
        return FastbootCommunicator(handle).sendCommand(command)
    }

    /**
     * 获取设备变量
     */
    fun getVariable(variable: String): String = sendCommand("getvar:$variable")

    /**
     * 检查是否有设备连接
     */
    fun hasConnectedDevices(): Boolean = detectFastbootDevices().isNotEmpty()

    /**
     * 清理资源
     */
    fun cleanup() {
        disconnect()
        LibUsb.exit(context)
    }

    /**
     * Fastboot设备信息数据类
     */
    data class FastbootDeviceInfo(
        val serialNumber: String,
        val productName: String,
        val vendorId: String,
        val productId: String,
        val device: Device
    ) {
        override fun toString(): String {
            return "设备: $serialNumber ($productName) - VID:PID $vendorId:$productId"
        }
    }


    /**
     * 批量传输测试器（Android Fastboot）
     */
    private class BulkTransferTester {
        private val endpoints = arrayOf(0x01.toByte(), 0x02.toByte(), 0x03.toByte())

        fun testCommunication(handle: DeviceHandle, command: String): Boolean {
            val commandBytes = command.toByteArray(Charsets.UTF_8)
            val sendBuffer = createBuffer(commandBytes)
            val transferred = IntBuffer.allocate(1)

            return endpoints.any { endpoint ->
                if (LibUsb.bulkTransfer(handle, endpoint, sendBuffer, transferred, 500) == LibUsb.SUCCESS) {
                    testReceive(handle, endpoint, transferred)
                } else {
                    sendBuffer.rewind()
                    false
                }
            }
        }

        private fun testReceive(handle: DeviceHandle, endpoint: Byte, transferred: IntBuffer): Boolean {
            val receiveBuffer = ByteBuffer.allocateDirect(64)
            val receiveEndpoint = (endpoint.toInt() or 0x80).toByte()

            return if (LibUsb.bulkTransfer(
                    handle,
                    receiveEndpoint,
                    receiveBuffer,
                    transferred,
                    500
                ) == LibUsb.SUCCESS
            ) {
                val response = extractResponse(receiveBuffer, transferred.get(0))
                isValidFastbootResponse(response)
            } else {
                false
            }
        }

        private fun createBuffer(data: ByteArray): ByteBuffer {
            val buffer = ByteBuffer.allocateDirect(data.size)
            buffer.put(data)
            buffer.rewind()
            return buffer
        }

        private fun extractResponse(buffer: ByteBuffer, length: Int): String {
            val responseBytes = ByteArray(length)
            buffer.get(responseBytes)
            return String(responseBytes, Charsets.UTF_8)
        }

        private fun isValidFastbootResponse(response: String): Boolean {
            return response.startsWith("OKAY") ||
                    response.startsWith("INFO") ||
                    response.contains("fastboot") ||
                    response.contains("version")
        }
    }

    /**
     * 控制传输测试器（uboot Fastboot）
     */
    private class ControlTransferTester {
        fun testCommunication(handle: DeviceHandle, command: String): Boolean {
            return try {
                val commandBytes = command.toByteArray(Charsets.UTF_8)
                val buffer = ByteBuffer.allocateDirect(commandBytes.size)
                buffer.put(commandBytes)
                buffer.rewind()

                val result = LibUsb.controlTransfer(
                    handle,
                    (LibUsb.REQUEST_TYPE_VENDOR or LibUsb.RECIPIENT_DEVICE or LibUsb.ENDPOINT_OUT),
                    0, 0, 0, buffer, 1000
                )
                result >= 0
            } catch (_: Exception) {
                false
            }
        }
    }

    /**
     * 中断传输测试器（uboot Fastboot）
     */
    private class InterruptTransferTester {
        private val endpoints = arrayOf(0x81.toByte(), 0x82.toByte(), 0x83.toByte())

        fun testCommunication(handle: DeviceHandle, command: String): Boolean {
            return try {
                val commandBytes = command.toByteArray(Charsets.UTF_8)
                val sendBuffer = ByteBuffer.allocateDirect(commandBytes.size)
                sendBuffer.put(commandBytes)
                sendBuffer.rewind()

                val transferred = IntBuffer.allocate(1)
                endpoints.any { endpoint ->
                    val result = LibUsb.interruptTransfer(handle, endpoint, sendBuffer, transferred, 500)
                    sendBuffer.rewind()
                    result == LibUsb.SUCCESS || result == LibUsb.ERROR_TIMEOUT
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    /**
     * Fastboot通信器
     */
    private class FastbootCommunicator(private val handle: DeviceHandle) {
        fun sendCommand(command: String): String {
            val commandBytes = command.toByteArray(Charsets.UTF_8)
            val buffer = ByteBuffer.allocateDirect(commandBytes.size)
            buffer.put(commandBytes)
            buffer.rewind()

            val transferred = IntBuffer.allocate(1)
            val sendResult = LibUsb.bulkTransfer(handle, 0x01.toByte(), buffer, transferred, 5000)

            if (sendResult != LibUsb.SUCCESS) {
                throw RuntimeException("发送命令失败: ${LibUsb.errorName(sendResult)}")
            }

            val responseBuffer = ByteBuffer.allocateDirect(1024)
            val receiveResult = LibUsb.bulkTransfer(handle, 0x81.toByte(), responseBuffer, transferred, 5000)

            if (receiveResult != LibUsb.SUCCESS) {
                throw RuntimeException("接收响应失败: ${LibUsb.errorName(receiveResult)}")
            }

            val responseBytes = ByteArray(transferred.get(0))
            responseBuffer.get(responseBytes)
            return String(responseBytes, Charsets.UTF_8)
        }
    }
}
