package com.example.pdfimagetools

import android.app.Application
import androidx.room.Room
import com.example.pdfimagetools.data.AppDb
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class App : Application() {
    val db: AppDb by lazy { Room.databaseBuilder(this, AppDb::class.java, "history.db").build() }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
