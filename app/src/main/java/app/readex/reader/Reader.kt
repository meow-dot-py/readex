package app.readex.reader

import android.app.Activity
import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch

@Composable
fun Reader(book:String,id:String,title:String,group:String,prefs:SharedPreferences,finish:()->Unit,exit:()->Unit) {
    val activity=LocalContext.current as Activity
    DisposableEffect(Unit){
        val controller=WindowCompat.getInsetsController(activity.window,activity.window.decorView)
        controller.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
    var menu by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(prefs.getString("mode","Scroll") ?: "Scroll") }
    var fit by rememberSaveable { mutableStateOf(prefs.getString("fit","Fit width") ?: "Fit width") }
    var zoom by rememberSaveable { mutableFloatStateOf(prefs.getFloat("zoom",1f)) }
    var simultaneous by remember { mutableIntStateOf(prefs.getInt("pageLimit",2)) }
    var ahead by remember { mutableIntStateOf(prefs.getInt("pageAhead",1)) }
    SideEffect { MangaDex.limitPages(simultaneous) }
    var revision by remember {mutableIntStateOf(0)}
    var cursor by rememberSaveable(id){mutableIntStateOf(prefs.getInt("page:$id",0))}
    var fraction by rememberSaveable(id){mutableFloatStateOf(prefs.getFloat("offset:$id",0f))}
    val scope=rememberCoroutineScope()
    fun position(page:Int,offset:Float) {
        cursor=page;fraction=offset
        prefs.edit().putInt("page:$id",page).putFloat("offset:$id",offset).apply()
    }
    fun scale(value:Float) {zoom=value.coerceIn(.75f,2.5f)}
    LaunchedEffect(zoom){ kotlinx.coroutines.delay(180);prefs.edit().putFloat("zoom",zoom).apply() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val w=maxWidth
        val h=maxHeight
        val widthPx=with(LocalDensity.current){w.toPx()}
        when(val result=load(id,revision){MangaDex.manifest(id)}) {
            Load.Busy->CircularProgressIndicator(Modifier.align(Alignment.Center))
            is Load.Failed->Column(Modifier.align(Alignment.Center)){
                Notice(result.message){revision++}
                TextButton(exit){Text("Back to catalog")}
            }
            is Load.Ready->{
                val pages=result.value.urls
                val count=pages.size
                LaunchedEffect(pages,cursor,ahead) {
                    kotlinx.coroutines.delay(180)
                    for(index in cursor+1..minOf(cursor+ahead,pages.lastIndex)) launch {
                        try { MangaDex.image(pages[index],true) }
                        catch (_: java.io.IOException) { /* The visible page offers retry if needed. */ }
                    }
                }
                key(mode,id) {
                    val first=cursor.coerceIn(0,count-1)
                    val list= rememberLazyListState(first,(fraction*widthPx).toInt().coerceAtLeast(0))
                    val pager= rememberPagerState(first){count}
                    if(mode=="Scroll") {
                        LaunchedEffect(list,widthPx) {
                            snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (p,off)->position(p,off/widthPx) }
                        }
                    } else {
                        LaunchedEffect(pager){snapshotFlow { pager.settledPage }.collect{position(it,0f)}}
                    }
                    fun jump(n:Int) { scope.launch {
                        if(mode=="Scroll") list.scrollToItem(n.coerceIn(0,count-1))
                        else pager.scrollToPage(n.coerceIn(0,count-1))
                    } }
                    val taps: (Float)->Unit = { part ->
                        if(mode=="Scroll"||zoom>1f||part in .28f..0.72f) {menu=!menu;if(!menu)settings=false}
                        else jump(cursor+if((part<.28f)==(mode=="Right to left")) 1 else -1)
                    }
                    if(mode=="Scroll") {
                        LazyColumn(state=list,modifier=Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                            items(count,key={it}){ p -> Page(pages[p],p,w,h,zoom,fit,false,taps,::scale){revision++} }
                        }
                    } else {
                        HorizontalPager(pager,reverseLayout=mode=="Right to left",userScrollEnabled=zoom<=1f,modifier=Modifier.fillMaxSize()){p->
                            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                                Page(pages[p],p,w,h,zoom,fit,true,taps,::scale){revision++}
                            }
                        }
                    }
                    if(menu) {
                        Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Paper.copy(alpha=.96f)).padding(8.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                TextButton(exit){Text("Exit")}
                                Text(book,Modifier.weight(1f),maxLines=2)
                                TextButton({settings=!settings}){Text("Settings")}
                            }
                            Text("$title · $group · MangaDex",color=Muted,fontSize=12.sp,maxLines=2)
                        }
                        Column(Modifier.fillMaxWidth().heightIn(max=h*.75f).align(Alignment.BottomCenter).background(Paper.copy(alpha=.97f)).verticalScroll(rememberScrollState()).padding(10.dp)){
                            if(settings){
                                Text("Reading mode")
                                ReaderChoices(listOf("Scroll","Right to left","Left to right"),mode){mode=it;prefs.edit().putString("mode",it).apply()}
                                Text("Page size")
                                ReaderChoices(listOf("Fit width","Fit page","Original size"),fit){fit=it;prefs.edit().putString("fit",it).apply()}
                                Text("Zoom · "+(zoom*100).toInt()+"%")
                                Slider(value=zoom,onValueChange=::scale,valueRange=.75f..2.5f)
                                Text("Simultaneous page loads")
                                ReaderChoices(listOf("1","2","3","4"),simultaneous.toString()){
                                    simultaneous=it.toInt();prefs.edit().putInt("pageLimit",simultaneous).apply()
                                }
                                Text("Pages to preload")
                                ReaderChoices(listOf("0","1","2","3","4"),ahead.toString()){
                                    ahead=it.toInt();prefs.edit().putInt("pageAhead",ahead).apply()
                                }
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                                TextButton({jump(cursor-1)},enabled=cursor>0){Text("Previous")}
                                Text("Page "+(cursor+1)+" / "+count)
                                TextButton({if(cursor==count-1) finish() else jump(cursor+1)}){Text(if(cursor==count-1)"Done" else "Next")}
                            }
                            if(count>1){
                                var scrub by remember(cursor){mutableFloatStateOf(cursor.toFloat())}
                                Slider(value=scrub,onValueChange={scrub=it},onValueChangeFinished={jump(scrub.toInt())},valueRange=0f..(count-1).toFloat())
                            }
                        }
                    } else {
                        TextButton({menu=true},Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Paper.copy(alpha=.85f),androidx.compose.foundation.shape.RoundedCornerShape(20.dp))){Text("${cursor+1} / $count · Menu")}
                    }
                }
            }
        }
    }
}
@Composable
private fun ReaderChoices(values:List<String>,selected:String,change:(String)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        values.forEach { FilterChip(selected==it,{change(it)},label={Text(it)}) }
    }
}

@Composable
private fun Page(url:String,index:Int,w:Dp,h:Dp,zoom:Float,fit:String,paged:Boolean,tap:(Float)->Unit,scale:(Float)->Unit,reload:()->Unit) {
    val warm=remember(url){MangaDex.cachedPage(url)}
    val load=if(warm!=null) Load.Ready(warm) else load(url){MangaDex.image(url,true)}
    val img=(load as? Load.Ready)?.value
    val ratio=img?.let { it.width.toFloat()/it.height } ?: MangaDex.knownRatio(url) ?: .67f
    val width=when(fit) {
        "Fit page"->minOf(w,h*ratio)
        "Original size"->with(LocalDensity.current){(img?.width?:w.roundToPx()).toDp()}
        else->w
    }*zoom
    val height=width/ratio
    val change by rememberUpdatedState(scale)
    val clicked by rememberUpdatedState(tap)
    val currentZoom by rememberUpdatedState(zoom)
    val pan=rememberScrollState()
    val vertical=if(paged&&height>h) Modifier.height(h).verticalScroll(rememberScrollState()) else Modifier
    Box(Modifier.width(w).then(vertical)
        .pointerInput(Unit){detectTapGestures(onDoubleTap={change(if(currentZoom>1f)1f else 1.75f)},onTap={clicked(it.x/size.width)})}
        .pointerInput(Unit){
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed=false)
                var value=currentZoom
                do {
                    val event=awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if(event.changes.count{it.pressed}>1){
                        value=(value*event.calculateZoom()).coerceIn(.75f,2.5f)
                        change(value);event.changes.forEach{it.consume()}
                    }
                } while(event.changes.any{it.pressed})
            }
        },contentAlignment=Alignment.Center){
        Box(Modifier.horizontalScroll(pan,enabled=width>w).width(width).height(height),contentAlignment=Alignment.Center){
            when(load){
                Load.Busy->{
                    var show by remember(url){mutableStateOf(false)}
                    LaunchedEffect(url){kotlinx.coroutines.delay(180);show=true}
                    if(show) CircularProgressIndicator()
                }
                is Load.Failed->Notice("Page ${index+1}: "+load.message,reload)
                is Load.Ready->Image(load.value.bitmap.asImageBitmap(),"Page ${index+1}",Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
            }
        }
    }
}

