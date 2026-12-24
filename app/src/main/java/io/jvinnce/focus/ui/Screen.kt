package io.jvinnce.focus.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StyleRes
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.widget.doAfterTextChanged
import io.jvinnce.focus.MainActivity
import io.jvinnce.focus.R
import io.jvinnce.focus.core.AppCatalog
import io.jvinnce.focus.core.AppEntry
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.helper.dpToPx
import io.jvinnce.focus.helper.getColorFromAttr

/** A scrolling page of text rows. [build] runs again every time the page comes to the front. */
abstract class Screen : BaseFragment() {
    protected val state by lazy { FocusState.get(requireContext()) }
    protected val catalog by lazy { AppCatalog(requireContext()) }
    protected lateinit var body: LinearLayout

    abstract fun LinearLayout.build()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dpToPx(), 72.dpToPx(), 24.dpToPx(), 72.dpToPx())
        }
        return FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryColorInverseTrans80))
            isClickable = true // keeps touches from reaching the home screen underneath
            addView(ScrollView(context).apply {
                id = R.id.scroll
                isVerticalScrollBarEnabled = false
                addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            })
        }
    }

    override fun onResume() {
        super.onResume()
        rebuild()
    }

    protected fun rebuild() {
        if (view == null) return
        body.removeAllViews()
        body.build()
    }

    protected fun open(screen: Screen) = (requireActivity() as MainActivity).open(screen)
    protected fun close() = parentFragmentManager.popBackStack()
}

private fun ViewGroup.addText(@StyleRes style: Int, text: CharSequence, top: Int, bottom: Int): TextView {
    val view = TextView(context, null, 0, style)
    view.text = text
    view.setPadding(0, top.dpToPx(), 0, bottom.dpToPx())
    addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return view
}

fun LinearLayout.heading(text: String) = addText(R.style.TextLarge, text, 0, 16)
fun LinearLayout.section(text: String) = addText(R.style.TextSmallBold, text, 32, 8)
fun LinearLayout.paragraph(text: CharSequence) = addText(R.style.TextSmall, text, 4, 12)
    .apply { setLineSpacing(2.dpToPx().toFloat(), 1f) }

fun LinearLayout.note(text: CharSequence) = addText(R.style.TextSmallLight, text, 0, 12)

/** A tappable line, with an optional [value] on the right. Returns the view menus can hang from. */
fun LinearLayout.row(label: String, value: String = "", onClick: (View) -> Unit): View {
    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        isFocusable = true
        minimumHeight = 48.dpToPx()
        gravity = Gravity.CENTER_VERTICAL
    }
    row.addView(
        TextView(context, null, 0, R.style.TextSmall).apply { text = label },
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    )
    if (value.isNotEmpty()) row.addView(TextView(context, null, 0, R.style.TextSmallBold).apply {
        text = value
        setPadding(12.dpToPx(), 0, 0, 0)
    })
    row.setOnClickListener(onClick)
    addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return row
}

/** The main thing to do on a page. */
fun LinearLayout.action(text: String, enabled: Boolean = true, onClick: () -> Unit): TextView =
    addText(R.style.TextMedium, text, 14, 14).apply {
        isFocusable = true
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        if (enabled) setOnClickListener { onClick() }
    }

fun LinearLayout.done(isDone: Boolean) = addText(
    R.style.TextSmallBold,
    context.getString(if (isDone) R.string.step_done else R.string.step_not_done), 4, 12
)

fun LinearLayout.picture(bitmap: Bitmap, description: String) {
    addView(ImageView(context).apply {
        setImageBitmap(bitmap)
        contentDescription = description
    }, LinearLayout.LayoutParams(260.dpToPx(), 260.dpToPx()).apply { setMargins(0, 8.dpToPx(), 0, 16.dpToPx()) })
}

fun textInput(context: Context, hint: String, value: String, type: Int, onChange: (String) -> Unit): AppCompatEditText =
    AppCompatEditText(context).apply {
        inputType = type
        setText(value)
        this.hint = hint
        setTextColor(context.getColorFromAttr(R.attr.primaryColor))
        setHintTextColor(context.getColorFromAttr(R.attr.primaryColorTrans50))
        doAfterTextChanged { onChange(it.toString()) }
    }

fun LinearLayout.input(hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT, onChange: (String) -> Unit) =
    textInput(context, hint, value, type, onChange).also {
        addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

/** A list of apps to tick. */
fun LinearLayout.checklist(apps: List<AppEntry>, isTicked: (AppEntry) -> Boolean, onTap: (AppEntry) -> Unit) {
    for (app in apps) {
        lateinit var view: TextView
        fun label() = (if (isTicked(app)) "✓  " else "     ") + app.label
        view = addText(R.style.TextMedium, label(), 10, 10)
        view.isFocusable = true
        view.isSelected = isTicked(app)
        view.setOnClickListener {
            onTap(app)
            view.text = label()
            view.isSelected = isTicked(app)
        }
    }
}
