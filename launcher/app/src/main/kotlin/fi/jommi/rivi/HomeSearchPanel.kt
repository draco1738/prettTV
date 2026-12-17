package fi.jommi.rivi

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal data class HomeSearchResult(val key:String,val label:String,val group:String,val isApp:Boolean=false,val open:()->Unit)
internal class HomeSearchState(var query:String="",var selectedKey:String?=null)

/** Query and results share one surface. Opening a result keeps the search behind it. */
internal class HomeSearchPanel(activity:Activity,initialState:HomeSearchState,
    private val appsOnly:Boolean=false,private var loading:Boolean=false,
    private var find:(String)->List<HomeSearchResult>):Dialog(activity) {
    // A guest neither sees nor overwrites the owner's previous query.
    private val state=if(appsOnly)HomeSearchState() else initialState
    private var failed=false
    private var restoreWhenReady=loading && state.selectedKey!=null
    private val scale=AppReadability.referenceScale(activity)
    private fun px(n:Int)=(n*scale+.5f).toInt().coerceAtLeast(1)
    private val input=EditText(context).apply {
        tag="home-search-query";id=View.generateViewId();hint=if(appsOnly)"App name" else "Title, app, genre or year";isSingleLine=true
        setTextColor(AppActionStyle.IVORY);setHintTextColor(AppActionStyle.MUTED);AppActionStyle.textSize(this,28,scale)
        backgroundTintList=null
        setBackgroundResource(R.drawable.oled_control)
        setPadding(px(22),0,px(22),0)
        imeOptions=EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isSaveEnabled=false
        setText(state.query)
        filters=arrayOf(android.text.InputFilter.LengthFilter(200))
    }
    private val status=TextView(context).apply { tag="home-search-status";setTextColor(AppActionStyle.MUTED);AppActionStyle.textSize(this,24,scale) }
    private val results=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    private val scroll=ScrollView(context).apply { tag="home-search-results";addView(results) }
    private val search=button("Search") { submit() }
    private val clear=button("Clear") { input.setText("");state.query="";state.selectedKey=null;submit();input.requestFocus() }
    private val back=button("Back") { dismiss() }
    private var limit=SearchPage.SIZE
    private var matches=emptyList<HomeSearchResult>()
    private val liveUpdate=Runnable { if(isShowing)updateQuery() }
    private val resultViews=ArrayList<Button>()
    private var rendered=0
    private var more:Button?=null
    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val page=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL;setPadding(px(64),px(40),px(64),px(40));setBackgroundColor(PrettTvColors.BACKGROUND) }
        page.addView(TextView(context).apply { setText(R.string.home_search_title);typeface=resources.getFont(R.font.oswald);setTextColor(AppActionStyle.IVORY);AppActionStyle.textSize(this,42,scale) })
        page.addView(TextView(context).apply {
            setText(if (appsOnly) R.string.home_search_guest_scope else R.string.home_search_scope)
            setTextColor(AppActionStyle.MUTED);AppActionStyle.textSize(this,23,scale)
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin=px(8);bottomMargin=px(24) })
        val bar=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL }
        bar.addView(input,LinearLayout.LayoutParams(0,px(70),1f).apply { rightMargin=px(24) })
        listOf(search,clear,back).forEach { control ->
            control.gravity=android.view.Gravity.CENTER
            control.minWidth=px(138)
            bar.addView(control,LinearLayout.LayoutParams(-2,px(70)).apply { leftMargin=px(10) })
        }
        page.addView(bar)
        page.addView(status,LinearLayout.LayoutParams(-1,-2).apply { topMargin=px(22);bottomMargin=px(12) })
        page.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(page)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(PrettTvColors.BACKGROUND));setLayout(-1,-1)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        input.setOnEditorActionListener { _,action,event ->
            if(action==EditorInfo.IME_ACTION_SEARCH || event?.let { it.keyCode==KeyEvent.KEYCODE_ENTER && it.action==KeyEvent.ACTION_UP }==true) { submit();true } else false
        }
        input.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) = Unit
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) = Unit
            override fun afterTextChanged(s:Editable?) {
                restoreWhenReady=false
                input.removeCallbacks(liveUpdate)
                // Keep the IME and text cursor intact while the user types or dictates.
                if(s.isNullOrBlank())updateQuery() else input.postDelayed(liveUpdate,120L)
            }
        })
        input.setOnKeyListener { _,code,event ->
            restoreWhenReady=false
            if(code==KeyEvent.KEYCODE_DPAD_DOWN && event.action==KeyEvent.ACTION_DOWN) {
                updateQuery()
                resultViews.firstOrNull()?.takeIf { rendered>0 }?.requestFocus()==true
            } else false
        }
        renderResults(true)
        setOnShowListener {
            val selected=results.findViewWithTag<View>("search-${state.selectedKey}")
            if(selected!=null)selected.requestFocus() else input.requestFocus()
            input.setSelection(input.text.length)
        }
    }
    private fun button(label:String,action:()->Unit)=Button(context).apply {
        id=View.generateViewId();text=label;AppActionStyle.button(this,scale);setOnClickListener { action() }
    }
    private fun submit() {
        updateQuery()
        (context.getSystemService(Activity.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(input.windowToken,0)
        if(rendered>0)resultViews.first().requestFocus()
    }
    private fun updateQuery() {
        input.removeCallbacks(liveUpdate)
        val next=input.text.toString().trim()
        if(next==state.query)return
        state.query=next
        state.selectedKey=null
        limit=SearchPage.SIZE
        renderResults(false)
        scroll.scrollTo(0,0)
    }
    /** Only replace the result pane on catalog refresh. Leave the active keyboard alone. */
    fun refresh(find:(String)->List<HomeSearchResult>) = update(find)
    fun update(find:(String)->List<HomeSearchResult>,loading:Boolean=false,failed:Boolean=false) {
        this.find=find
        this.loading=loading
        this.failed=failed
        if(!isShowing)return
        val selected=results.hasFocus()
        val paging=more?.hasFocus()==true
        if(input.text.toString().trim()!=state.query) {
            updateQuery()
            return
        }
        renderResults(true)
        if(selected || (restoreWhenReady && !loading && input.hasFocus())) {
            val active=if(paging && more!=null)more else results.findViewWithTag<View>("search-${state.selectedKey}")
            (active ?: input).requestFocus()
        }
        if(!loading)restoreWhenReady=false
    }
    private fun renderResults(restore:Boolean) {
        val updated=when {
            state.query.isBlank()->emptyList()
            appsOnly->find(state.query).filter { it.isApp }
            else->find(state.query)
        }
        status.visibility=if(state.query.isBlank())View.GONE else View.VISIBLE
        status.text=when {
            state.query.isBlank()->""
            loading->"Searching local titles…"
            failed->"Only apps are available. Reopen Search to try again."
            updated.isEmpty()->"No matches. Try a shorter name."
            updated.size==1->"1 result"
            else->"${updated.size} results"
        }
        // Artwork and progress can refresh without changing a single search row. Keep the
        // active view hierarchy and replace the actions so launches use the latest episode.
        if(restore && rendered>0 && updated.size==matches.size && updated.indices.all { index ->
                val old=matches[index]
                val next=updated[index]
                old.key==next.key && old.label==next.label && old.group==next.group
            }) {
            matches=updated
            return
        }
        results.removeAllViews()
        rendered=0
        more=null
        matches=updated
        if(restore) {
            val index=matches.indexOfFirst { it.key==state.selectedKey }
            limit=maxOf(limit,SearchPage.limit(index))
            if(index<0 && !loading)state.selectedKey=null
        }
        appendPage()
        // Keep one spare page for fast key repeats without pinning a previous long result set.
        while(resultViews.size>maxOf(rendered,SearchPage.SIZE))resultViews.removeAt(resultViews.lastIndex)
        for(index in rendered until resultViews.size) {
            resultViews[index].text=null
            resultViews[index].tag=null
        }
    }
    private fun appendPage() {
        more?.let { results.removeView(it) }
        more=null
        var group=matches.getOrNull(rendered-1)?.group.orEmpty()
        while(rendered<minOf(matches.size,limit)) {
            val index=rendered++
            val item=matches[index]
            if(group!=item.group) {
                group=item.group
                results.addView(TextView(context).apply { text=group;setTextColor(AppActionStyle.MUTED);AppActionStyle.textSize(this,23,scale) },LinearLayout.LayoutParams(-1,-2).apply { topMargin=px(14);bottomMargin=px(6) })
            }
            // Bind reusable controls by position. Never retain old program callbacks in hidden views.
            val b=resultViews.getOrNull(index) ?: button("") {
                if(input.text.toString().trim()!=state.query)updateQuery()
                else matches.getOrNull(index)?.let { current ->
                    state.selectedKey=current.key
                    current.open()
                }
            }.apply {
                gravity=android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setOnFocusChangeListener { _,focused -> if(focused)state.selectedKey=matches.getOrNull(index)?.key }
                resultViews.add(this)
            }
            b.text=item.label
            b.tag="search-${item.key}"
            results.addView(b,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=px(4) })
        }
        val buttons=ArrayList(resultViews.subList(0,rendered))
        if(matches.size>limit) {
            val b=button("More results") {
                val firstNew=rendered
                limit+=SearchPage.SIZE
                appendPage()
                resultViews.getOrNull(firstNew)?.requestFocus()
            }
            more=b
            buttons+=b
            results.addView(b)
        }
        val top=listOf(input,search,clear,back)
        top.forEachIndexed { i,v ->
            v.nextFocusLeftId=top[(i-1).coerceAtLeast(0)].id;v.nextFocusRightId=top[(i+1).coerceAtMost(top.lastIndex)].id
            v.nextFocusUpId=v.id;v.nextFocusDownId=buttons.firstOrNull()?.id ?: v.id
        }
        buttons.forEachIndexed { i,b ->
            b.nextFocusUpId=buttons.getOrNull(i-1)?.id ?: input.id;b.nextFocusDownId=buttons.getOrNull(i+1)?.id ?: b.id
            b.nextFocusLeftId=b.id;b.nextFocusRightId=b.id
        }
    }
    override fun dismiss() {
        input.removeCallbacks(liveUpdate)
        val query=input.text.toString().take(200).trim()
        if(query!=state.query)state.selectedKey=null
        state.query=query
        super.dismiss()
    }
}
