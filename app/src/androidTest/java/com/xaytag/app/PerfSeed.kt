package com.xaytag.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xaytag.app.core.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Füllt den Kalender für die Tempomessung, läuft nur auf Wunsch. */
@RunWith(AndroidJUnit4::class)
class PerfSeed {
    @Test fun seed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seed") == "yes")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val repeats = listOf("", "", "", "", "", "", "", "weekly", "monthly", "weekdays")
        val list = (0 until 500).map { i ->
            val d = LocalDate.now().minusDays(200).plusDays((i * 7L) % 500)
            Item(newId(), if (i % 9 == 0) Kind.TASK else Kind.EVENT, "Entry $i", d.atTime(8 + i % 10, 0), d.atTime(9 + i % 10, 0), calendar = listOf(PERSONAL, "work", "school")[i % 3], repeat = repeats[i % 10], remind = listOf(10)).clean()
        }
        runBlocking { withContext(Dispatchers.Main) { app.store.ready.await(); app.store.deleteForever(app.store.all!!.map { it.id }); app.store.startWith("month"); app.store.put(list); app.store.flush() } }
    }
}
