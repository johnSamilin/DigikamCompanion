package ru.example.ninexfifteen

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.io.File
import kotlin.math.roundToInt

class PhotoSliderActivity : Activity() {
    private lateinit var detailsPanel: LinearLayout
    private lateinit var pathView: TextView
    private lateinit var tagsView: TextView
    private lateinit var sliderAdapter: SliderAdapter
    private lateinit var faceBar: LinearLayout
    private lateinit var faceHint: TextView
    private lateinit var markFacesButton: Button
    private lateinit var openWithButton: Button
    private lateinit var shareButton: Button
    private lateinit var makeAnotherButton: Button
    private var similarPhotosButton: Button? = null
    private lateinit var photos: List<String>
    private var currentPhotoPosition = 0
    private var hiddenPanelOffset = 0f
    private var panelIsVisible = false
    private var tagLoadGeneration = 0
    private var faceLoadGeneration = 0
    private var faceMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        photos = PhotoSession.paths
        if (photos.isEmpty()) {
            finish()
            return
        }

        val initialPosition = (savedInstanceState?.getInt(EXTRA_POSITION) ?: intent.getIntExtra(EXTRA_POSITION, 0))
            .coerceIn(0, photos.lastIndex)
        faceMode = savedInstanceState?.getBoolean(FACE_MODE) == true
        sliderAdapter = SliderAdapter(photos, ::editFace)
        val slider = ViewPager2(this).apply {
            adapter = sliderAdapter
            setCurrentItem(initialPosition, false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    post { if (currentItem == position && position != currentPhotoPosition) showPhotoPath(position) }
                }
            })
        }
        val root = FrameLayout(this).apply {
            addView(slider, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            faceBar = createFaceBar()
            addView(faceBar, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP,
            ))
        }
        detailsPanel = createDetailsPanel().also { panel ->
            root.addView(panel, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.8f).toInt(),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ))
            panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                hiddenPanelOffset = (panel.height - dp(GRAB_HEIGHT_DP)).coerceAtLeast(0).toFloat()
                panel.translationY = if (panelIsVisible) 0f else hiddenPanelOffset
            }
        }
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                updateDetailsPanelWidth(root)
            }
        }
        setContentView(root)
        showPhotoPath(initialPosition)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(EXTRA_POSITION, currentPhotoPosition)
        outState.putBoolean(FACE_MODE, faceMode)
    }

    private fun createFaceBar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        PunkStyle.panel(this)
        faceHint = TextView(context).apply {
            setPadding(dp(12), dp(4), dp(8), dp(4))
            PunkStyle.label(this)
        }
        addView(faceHint, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(context).apply {
            text = "Done"
            PunkStyle.button(this)
            setOnClickListener { setFaceMode(false) }
        })
    }

    private fun createDetailsPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        PunkStyle.panel(this)

        val grabStrip = View(this@PhotoSliderActivity).apply {
            contentDescription = "Drag photo details"
            setOnTouchListener(::handlePanelDrag)
        }
        addView(grabStrip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(GRAB_HEIGHT_DP),
        ))

        val content = LinearLayout(this@PhotoSliderActivity).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(ScrollView(this@PhotoSliderActivity).apply { addView(content) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))

        pathView = TextView(this@PhotoSliderActivity).apply {
            PunkStyle.label(this)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            textSize = 16f
        }
        content.addView(pathView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        tagsView = TextView(this@PhotoSliderActivity).apply {
            PunkStyle.label(this)
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        content.addView(tagsView)

        if (SearchEdition.enabled) {
            val button = Button(this@PhotoSliderActivity).apply {
                text = "Find similar photos"
                PunkStyle.button(this)
                setOnClickListener {
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_SIMILAR_PHOTO, photos[currentPhotoPosition]))
                    finish()
                }
            }
            similarPhotosButton = button
            content.addView(button, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        }

        content.addView(Button(this@PhotoSliderActivity).apply {
            text = "Edit tags"
            PunkStyle.button(this)
            setOnClickListener {
                PhotoTagEditor.open(this@PhotoSliderActivity, listOf(photos[currentPhotoPosition])) {
                    setResult(RESULT_OK)
                    showPhotoTags(currentPhotoPosition)
                }
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(16), 0, dp(16), dp(8)) })

        markFacesButton = Button(this@PhotoSliderActivity).apply {
            text = "Mark faces"
            PunkStyle.button(this)
            setOnClickListener {
                setFaceMode(true)
                showDetailsPanel(false)
            }
        }
        content.addView(markFacesButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(16), 0, dp(16), dp(8)) })

        openWithButton = Button(this@PhotoSliderActivity).apply {
            text = "Open with"
            PunkStyle.button(this)
            setOnClickListener { openVisiblePhoto() }
        }
        content.addView(openWithButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(16), 0, dp(16), dp(8)) })

        makeAnotherButton = Button(this@PhotoSliderActivity).apply {
            text = "Make another"
            PunkStyle.button(this)
            setOnClickListener { makeAnotherPhoto() }
        }
        content.addView(makeAnotherButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(16), 0, dp(16), dp(8)) })

        shareButton = Button(this@PhotoSliderActivity).apply {
            text = "Share"
            PunkStyle.button(this)
            setOnClickListener { shareVisiblePhoto() }
        }
        content.addView(shareButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(16), 0, dp(16), dp(16)) })
    }

    private fun updateDetailsPanelWidth(root: FrameLayout) {
        val availableWidth = root.width
        if (availableWidth == 0) return

        val width = (availableWidth * detailsPanelWidthFraction()).roundToInt()
        val layoutParams = detailsPanel.layoutParams as FrameLayout.LayoutParams
        if (layoutParams.width != width) {
            layoutParams.width = width
            layoutParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            detailsPanel.layoutParams = layoutParams
        }
    }

    private fun detailsPanelWidthFraction() = when (resources.configuration.orientation) {
        Configuration.ORIENTATION_LANDSCAPE -> LANDSCAPE_PANEL_WIDTH_FRACTION
        else -> PORTRAIT_PANEL_WIDTH_FRACTION
    }

    private var dragStartY = 0f
    private var dragStartTranslation = 0f

    private fun handlePanelDrag(view: View, event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            dragStartY = event.rawY
            dragStartTranslation = detailsPanel.translationY
            true
        }

        MotionEvent.ACTION_MOVE -> {
            detailsPanel.translationY = (dragStartTranslation + event.rawY - dragStartY)
                .coerceIn(0f, hiddenPanelOffset)
            true
        }

        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            showDetailsPanel(detailsPanel.translationY < hiddenPanelOffset / 2)
            true
        }

        else -> false
    }

    private fun showDetailsPanel(visible: Boolean) {
        panelIsVisible = visible
        detailsPanel.animate()
            .translationY(if (visible) 0f else hiddenPanelOffset)
            .setDuration(PANEL_ANIMATION_DURATION_MS)
            .start()
    }

    private fun showPhotoPath(position: Int) {
        currentPhotoPosition = position
        pathView.text = photos[position]
        showPhotoTags(position)
        if (faceMode) showFaces(position)
    }

    private fun setFaceMode(enabled: Boolean) {
        faceMode = enabled
        markFacesButton.isEnabled = !enabled
        if (enabled) {
            showFaces(currentPhotoPosition)
        } else {
            faceLoadGeneration++
            faceBar.visibility = View.GONE
            sliderAdapter.setFaceSelection(null, null)
        }
    }

    private fun showFaces(position: Int) {
        val generation = ++faceLoadGeneration
        val path = photos[position]
        markFacesButton.isEnabled = false
        faceBar.visibility = View.VISIBLE
        faceHint.text = "Loading faces…"
        sliderAdapter.setFaceSelection(null, null)
        TagDialogs.run(this, { loadFaces(path) }) { result ->
            if (generation != faceLoadGeneration) return@run
            result.onSuccess {
                faceHint.text = "Tap a face to mark it. Tap a frame to edit."
                sliderAdapter.setFaceSelection(position, it)
            }.onFailure {
                faceHint.text = "Unable to load faces: ${it.message}"
            }
        }
    }

    private fun editFace(
        position: Int,
        faces: DigikamLibrary.FaceSelection,
        region: FaceRegion,
        previous: FaceMark?,
        clearDraft: () -> Unit,
    ) {
        if (!faceMode || position != currentPhotoPosition) {
            clearDraft()
            return
        }
        PhotoFaceEditor.open(this, photos[position], faces, region, previous) { changed ->
            clearDraft()
            if (changed && !isDestroyed && !isFinishing) {
                setResult(RESULT_OK)
                showPhotoTags(currentPhotoPosition)
                if (faceMode) showFaces(currentPhotoPosition)
            }
        }
    }

    private fun showPhotoTags(position: Int) {
        val path = photos[position]
        val generation = ++tagLoadGeneration
        tagsView.text = "Loading tags..."
        Thread {
            val result = runCatching { DigikamLibrary(this).loadPhotoTags(listOf(path)) }
            runOnUiThread {
                if (generation != tagLoadGeneration) return@runOnUiThread
                tagsView.text = result.fold(
                    onSuccess = { selection ->
                        val tagIds = selection.tagsByPhoto[path].orEmpty()
                        val names = selection.tags.filter { it.id in tagIds }.map { it.name }
                        if (names.isEmpty()) "Tags: none" else "Tags: ${names.joinToString()}"
                    },
                    onFailure = { "Unable to load tags: ${it.message}" },
                )
            }
        }.start()
    }

    private fun shareVisiblePhoto() {
        val photo = File(photos[currentPhotoPosition])
        if (!photo.isFile) {
            Toast.makeText(this, "Photo not found", Toast.LENGTH_SHORT).show()
            return
        }

        setPhotoActionsEnabled(false)
        Thread {
            val result = runCatching { createExternalAccessUri(photo) }
            runOnUiThread {
                setPhotoActionsEnabled(true)
                result.onSuccess { uri ->
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = contentResolver.getType(Uri.fromFile(photo)) ?: "image/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newUri(contentResolver, "Photo", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { startActivity(Intent.createChooser(sendIntent, "Share photo")) }
                        .onFailure { Toast.makeText(this, "No app available to share this photo", Toast.LENGTH_SHORT).show() }
                }.onFailure {
                    Toast.makeText(this, "Unable to prepare photo for sharing", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun openVisiblePhoto() {
        val photo = File(photos[currentPhotoPosition])
        if (!photo.isFile) {
            Toast.makeText(this, "Photo not found", Toast.LENGTH_SHORT).show()
            return
        }

        setPhotoActionsEnabled(false)
        Thread {
            val result = runCatching { createExternalAccessUri(photo) }
            runOnUiThread {
                setPhotoActionsEnabled(true)
                result.onSuccess { uri ->
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, contentResolver.getType(Uri.fromFile(photo)) ?: "image/*")
                        clipData = ClipData.newUri(contentResolver, "Photo", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { startActivity(viewIntent) }
                        .onFailure { Toast.makeText(this, "No app available to open this photo", Toast.LENGTH_SHORT).show() }
                }.onFailure {
                    Toast.makeText(this, "Unable to prepare photo for opening", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun makeAnotherPhoto() {
        val photo = File(photos[currentPhotoPosition])
        if (!photo.isFile) {
            Toast.makeText(this, "Photo not found", Toast.LENGTH_SHORT).show()
            return
        }

        startActivity(Intent(this, CameraActivity::class.java).putExtra(CameraActivity.EXTRA_REFERENCE_PATH, photo.path))
    }

    private fun setPhotoActionsEnabled(isEnabled: Boolean) {
        openWithButton.isEnabled = isEnabled
        makeAnotherButton.isEnabled = isEnabled
        similarPhotosButton?.isEnabled = isEnabled
        shareButton.isEnabled = isEnabled
    }

    private fun createExternalAccessUri(photo: File): Uri {
        val shareDirectory = File(cacheDir, "shared-photos").apply {
            deleteRecursively()
            mkdirs()
        }
        val sharedPhoto = File(shareDirectory, photo.name)
        photo.copyTo(sharedPhoto, overwrite = true)
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", sharedPhoto)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private class SliderAdapter(
        private val paths: List<String>,
        private val onFaceTap: (Int, DigikamLibrary.FaceSelection, FaceRegion, FaceMark?, () -> Unit) -> Unit,
    ) : RecyclerView.Adapter<SliderViewHolder>() {
        private var facePosition: Int? = null
        private var faceSelection: DigikamLibrary.FaceSelection? = null

        fun setFaceSelection(position: Int?, selection: DigikamLibrary.FaceSelection?) {
            val previous = facePosition
            facePosition = position
            faceSelection = selection
            previous?.let { notifyItemChanged(it, FACE_OVERLAY) }
            if (position != previous) position?.let { notifyItemChanged(it, FACE_OVERLAY) }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SliderViewHolder {
            val imageView = ZoomImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val missingView = TextView(parent.context).apply {
                text = "Photo not found"
                gravity = android.view.Gravity.CENTER
                PunkStyle.label(this)
            }
            return SliderViewHolder(FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                addView(imageView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                addView(missingView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            }, imageView, missingView)
        }

        override fun onBindViewHolder(holder: SliderViewHolder, position: Int) {
            val photo = File(paths[position])
            holder.missingView.visibility = if (holder.imageView.showPhoto(photo)) {
                View.GONE
            } else {
                val message = if (photo.isFile) "Unable to open photo" else "Photo not found"
                holder.missingView.text = "$message\n${photo.path}"
                View.VISIBLE
            }
            bindFaces(holder, position)
        }

        override fun onBindViewHolder(holder: SliderViewHolder, position: Int, payloads: MutableList<Any>) {
            if (FACE_OVERLAY in payloads) bindFaces(holder, position) else onBindViewHolder(holder, position)
        }

        private fun bindFaces(holder: SliderViewHolder, position: Int) {
            val selection = faceSelection.takeIf { position == facePosition }
            if (selection == null) {
                holder.imageView.showFaces(null, null)
            } else {
                holder.imageView.showFaces(selection) { region, previous, clearDraft ->
                    onFaceTap(position, selection, region, previous, clearDraft)
                }
            }
        }

        override fun getItemCount() = paths.size
    }

    private class SliderViewHolder(
        view: android.view.View,
        val imageView: ZoomImageView,
        val missingView: TextView,
    ) : RecyclerView.ViewHolder(view)

    companion object {
        internal const val EXTRA_SIMILAR_PHOTO = "similar_photo"
        private const val EXTRA_POSITION = "position"
        private const val FACE_MODE = "face_mode"
        private const val FACE_OVERLAY = "face_overlay"
        private const val GRAB_HEIGHT_DP = 30
        private const val PANEL_ANIMATION_DURATION_MS = 180L
        private const val PORTRAIT_PANEL_WIDTH_FRACTION = 0.9f
        private const val LANDSCAPE_PANEL_WIDTH_FRACTION = 0.25f
    }
}
