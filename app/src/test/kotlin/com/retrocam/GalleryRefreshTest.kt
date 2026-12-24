package com.retrocam

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.retrocam.data.PhotoLibrary
import com.retrocam.gallery.GalleryScreen
import com.retrocam.gallery.GalleryViewModel
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A photo that finishes developing while the gallery is open must appear there by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class GalleryRefreshTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var library: PhotoLibrary

    @Before fun setUp() {
        FakeMedia.ids.clear()
        Robolectric.setupContentProvider(FakeMedia::class.java, MediaStore.AUTHORITY)
        library = PhotoLibrary(ApplicationProvider.getApplicationContext())
    }

    private val developing = mutableStateOf(0)

    private fun open(photos: Int) {
        FakeMedia.ids += 1L..photos
        val vm = GalleryViewModel(library)
        rule.setContent { GalleryScreen(vm, library, developing.value, onClose = {}) }
        waitFor("Photo 1 of $photos. Long press to select.")
    }

    private fun waitFor(description: String) {
        rule.waitUntil(5_000) {
            runCatching { rule.onNodeWithContentDescription(description).assertIsDisplayed() }.isSuccess
        }
    }

    @Test fun onePhoto() {
        open(30)
        FakeMedia.ids += 31L
        library.notifyChanged()
        waitFor("Photo 1 of 31. Long press to select.")
    }

    @Test fun severalPhotos() {
        open(30)
        FakeMedia.ids += 31L..34L
        library.notifyChanged()
        waitFor("Photo 1 of 34. Long press to select.")
    }

    @Test fun developingFrameGivesWayToThePhoto() {
        developing.value = 1
        open(30)
        waitFor("Developing")
        FakeMedia.ids += 31L
        library.notifyChanged()
        developing.value = 0
        waitFor("Photo 1 of 31. Long press to select.")
        rule.onNodeWithContentDescription("Developing").assertDoesNotExist()
    }

    @Test fun lateChangeInTheSystemIndex() {
        open(30)
        FakeMedia.ids += 31L // the index catches up without the app saying anything
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val resolver = ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver
        val observers = shadowOf(resolver).getContentObservers(images)
        assertEquals(1, observers.size)
        observers.forEach { it.dispatchChange(false, images) }
        waitFor("Photo 1 of 31. Long press to select.")
    }

    @Test fun staysPutWhenScrolledAway() {
        open(60)
        rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToIndex(30)
        FakeMedia.ids += 61L
        library.notifyChanged()
        waitFor("Photo 34 of 61. Long press to select.")
        rule.onNodeWithContentDescription("Photo 1 of 61. Long press to select.").assertDoesNotExist()
    }
}

class FakeMedia : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor =
        MatrixCursor(projection!!).apply {
            ids.sortedDescending().forEach { id -> addRow(arrayOf<Any>(id, "p$id.jpg", 1_000_000L + id, 1_000L)) }
        }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object { val ids: MutableSet<Long> = java.util.concurrent.ConcurrentSkipListSet() }
}
