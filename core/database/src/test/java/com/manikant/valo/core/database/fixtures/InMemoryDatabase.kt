package com.manikant.valo.core.database.fixtures

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.manikant.valo.core.database.ValoDatabase

/**
 * The real schema in memory, without encryption: SQLCipher's native library doesn't load on the
 * JVM, and the DAOs and schema don't depend on the open-helper factory.
 */
fun inMemoryDatabase(): ValoDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ValoDatabase::class.java).build()
