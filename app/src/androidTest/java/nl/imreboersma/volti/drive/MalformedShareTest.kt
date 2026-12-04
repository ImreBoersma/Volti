package nl.imreboersma.volti.drive

import android.content.Intent
import android.os.Parcel
import android.os.Parcelable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.imreboersma.volti.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Another app shares what Android cannot read back. Volti stays open and says that it could not read the share. */
@RunWith(AndroidJUnit4::class)
class MalformedShareTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    /** Only this test knows the class. When Volti reads it back, it finds no such class, as with a broken share. */
    class Unknown : Parcelable {
        override fun describeContents() = 0
        override fun writeToParcel(dest: Parcel, flags: Int) = Unit

        companion object CREATOR : Parcelable.Creator<Unknown> {
            override fun createFromParcel(source: Parcel) = Unknown()
            override fun newArray(size: Int) = arrayOfNulls<Unknown>(size)
        }
    }

    @Test
    fun aShareThatCantBeReadIsSaidAndVoltiStays() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val share = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .putExtra(Intent.EXTRA_STREAM, Unknown())
        // As it arrives from another app, but it names a class that Android cannot find. In the parcel, Unknown becomes
        // Unknowx, a class that does not exist.
        val parcel = Parcel.obtain()
        val arrived = try {
            share.writeToParcel(parcel, 0)
            val bytes = parcel.marshall()
            val from = "Unknown".toByteArray(Charsets.UTF_16LE)
            val at = (0..bytes.size - from.size).first { i -> from.indices.all { bytes[i + it] == from[it] } }
            "Unknowx".toByteArray(Charsets.UTF_16LE).copyInto(bytes, at)
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            Intent.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
        ActivityScenario.launch<MainActivity>(arrived).use {
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("The shared file wasn't imported", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
    }
}
