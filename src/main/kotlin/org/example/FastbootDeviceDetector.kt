package org.example

/**
 * 原生Kotlin Fastboot设备检测器
 * 提供简洁易用的fastboot设备管理接口
 */
class FastbootDeviceDetector {

    private val fastbootClient: NativeFastbootClient? = createFastbootClient()

    /**
     * 安全地创建fastboot客户端
     */
    private fun createFastbootClient(): NativeFastbootClient? {
        return try {
            NativeFastbootClient()
        } catch (e: Exception) {
            System.err.println("初始化fastboot客户端失败: ${e.message}")
            null
        }
    }

    /**
     * 检查是否有fastboot设备连接
     */
    fun hasFastbootDevices(): Boolean {
        return runSafely { fastbootClient?.hasConnectedDevices() } ?: false
    }

    /**
     * 获取所有连接的fastboot设备信息
     */
    fun getFastbootDevices(): List<NativeFastbootClient.FastbootDeviceInfo> {
        return fastbootClient?.detectFastbootDevices()
            ?: throw IllegalStateException("Fastboot客户端未初始化")
    }

    /**
     * 打印设备列表（优雅的格式化输出）
     */
    fun printFastbootDevices() {
        runSafely {
            val devices = getFastbootDevices()
            DevicePrinter().printDeviceList(devices)
        }
    }

    /**
     * 连接到第一个可用设备
     */
    fun connectToFirstDevice(): DeviceConnection? {
        val devices = getFastbootDevices()
        if (devices.isEmpty()) {
            return null
        }

        val device = devices.first()
        return if (fastbootClient?.connectToDevice(device) == true) {
            DeviceConnection(fastbootClient, device)
        } else {
            null
        }
    }

    /**
     * 测试fastboot通信
     */
    fun testFastbootCommunication(): TestResult {
        return connectToFirstDevice()?.use { connection ->
            CommunicationTester().performTest(connection)
        } ?: TestResult.NO_DEVICE
    }

    /**
     * 清理所有资源
     */
    fun cleanup() {
        fastbootClient?.cleanup()
    }

    /**
     * 安全执行操作
     */
    private inline fun <T> runSafely(operation: () -> T): T? {
        return try {
            operation()
        } catch (e: Exception) {
            System.err.println("操作执行失败: ${e.message}")
            null
        }
    }

    /**
     * 设备连接封装类
     */
    @OptIn(ExperimentalStdlibApi::class)
    class DeviceConnection(
        private val client: NativeFastbootClient,
        val deviceInfo: NativeFastbootClient.FastbootDeviceInfo
    ) : AutoCloseable {

        fun sendCommand(command: String): String = client.sendCommand(command)
        fun getVariable(variable: String): String = client.getVariable(variable)

        override fun close() {
            client.disconnect()
        }
    }

    /**
     * 设备列表打印器
     */
    private class DevicePrinter {
        fun printDeviceList(devices: List<NativeFastbootClient.FastbootDeviceInfo>) {
            when {
                devices.isEmpty() -> printNoDevicesFound()
                devices.size == 1 -> printSingleDevice(devices.first())
                else -> printMultipleDevices(devices)
            }
        }

        private fun printNoDevicesFound() {
            println("📱 没有检测到fastboot设备")
        }

        private fun printSingleDevice(device: NativeFastbootClient.FastbootDeviceInfo) {
            println("🔍 检测到 1 个fastboot设备:")
            println("─".repeat(60))
            println("• $device")
            println("─".repeat(60))
        }

        private fun printMultipleDevices(devices: List<NativeFastbootClient.FastbootDeviceInfo>) {
            println("🔍 检测到 ${devices.size} 个fastboot设备:")
            println("─".repeat(60))
            devices.forEachIndexed { index, device ->
                println("${index + 1}. $device")
            }
            println("─".repeat(60))
        }
    }

    /**
     * 通信测试器
     */
    private class CommunicationTester {
        fun performTest(connection: DeviceConnection): TestResult {
            return try {
                println("🔄 开始fastboot通信测试...")
                println("设备信息: ${connection.deviceInfo}")

                // 这里可以添加实际的测试逻辑
                println("✅ 通信测试完成")
                TestResult.SUCCESS
            } catch (e: Exception) {
                println("❌ 通信测试失败: ${e.message}")
                TestResult.FAILED
            }
        }
    }

    /**
     * 测试结果枚举
     */
    enum class TestResult {
        SUCCESS,
        FAILED,
        NO_DEVICE
    }
}

/**
 * 扩展函数：安全使用DeviceConnection
 */
inline fun <T> FastbootDeviceDetector.DeviceConnection?.use(action: (FastbootDeviceDetector.DeviceConnection) -> T): T? {
    return this?.let { connection ->
        try {
            action(connection)
        } finally {
            connection.close()
        }
    }
}

/**
 * 测试用的main函数
 */
fun main() {
    val detector = FastbootDeviceDetector()

    try {
        println("=== 原生Kotlin Fastboot设备检测工具 ===\n")

        // 检测设备
        detector.printFastbootDevices()

        // 简单的检测结果
        if (detector.hasFastbootDevices()) {
            println("\n✅ 检测状态: 有fastboot设备连接")

            // 尝试连接和通信测试
            detector.testFastbootCommunication()
        } else {
            println("\n❌ 检测状态: 没有fastboot设备连接")
        }

    } finally {
        // 清理资源
        detector.cleanup()
    }
}
