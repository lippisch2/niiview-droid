package com.mricrogl.android

object Dcm2NiixBridge {
    init {
        System.loadLibrary("dcm2niix_jni")
    }

    fun interface LogCallback {
        fun onLog(line: String)
    }

    external fun convertDirectory(inputDir: String, outputDir: String, callback: LogCallback?): Int
    external fun listSeries(inputDir: String, outputDir: String, callback: LogCallback?): String
    external fun convertSeries(inputDir: String, outputDir: String, series: DoubleArray, callback: LogCallback?): Int
}
