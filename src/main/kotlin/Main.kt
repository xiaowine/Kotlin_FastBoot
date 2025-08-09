package org.example

fun main() {
    println("=== 原生Kotlin Fastboot设备检测演示 ===\n")

    FastbootDeviceManager().run()
}

/**
 * Fastboot设备管理器
 * 统一管理设备检测、连接和操作
 */
class FastbootDeviceManager {

    fun run() {
        val detector = FastbootDeviceDetector()

        try {
            performDeviceDetection(detector)
            performDeviceOperations(detector)
        } catch (e: Exception) {
            println("❌ 程序运行出错: ${e.message}")
            e.printStackTrace()
        } finally {
            detector.cleanup()
            println("\n程序结束，已清理所有资源")
        }
    }

    private fun performDeviceDetection(detector: FastbootDeviceDetector) {
        println("🔍 正在扫描fastboot设备...")
        detector.printFastbootDevices()

        when {
            !detector.hasFastbootDevices() -> {
                println("\n📱 当前没有fastboot设备连接")
                return
            }
            else -> {
                println("\n🔗 检测状态: 有fastboot设备连接")
                printDeviceDetails(detector)
            }
        }
    }

    private fun printDeviceDetails(detector: FastbootDeviceDetector) {
        val devices = detector.getFastbootDevices()
        println("连接的设备数量: ${devices.size}")

        devices.forEachIndexed { index, device ->
            println("\n设备 ${index + 1} 详细信息:")
            println("  序列号: ${device.serialNumber}")
            println("  产品名: ${device.productName}")
            println("  厂商ID: ${device.vendorId}")
            println("  产品ID: ${device.productId}")
        }
    }

    private fun performDeviceOperations(detector: FastbootDeviceDetector) {
        if (detector.hasFastbootDevices()) {
            println("\n🔧 正在执行设备操作...")

            val testResult = detector.testFastbootCommunication()
            handleTestResult(testResult)
        }
    }

    private fun handleTestResult(result: FastbootDeviceDetector.TestResult) {
        when (result) {
            FastbootDeviceDetector.TestResult.SUCCESS ->
                println("✅ 设备通信测试成功")
            FastbootDeviceDetector.TestResult.FAILED ->
                println("❌ 设备通信测试失败")
            FastbootDeviceDetector.TestResult.NO_DEVICE ->
                println("⚠️ 没有可用设备进行测试")
        }
    }
}