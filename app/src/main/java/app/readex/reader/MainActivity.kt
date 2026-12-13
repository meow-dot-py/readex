package app.readex.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import android.net.ConnectivityManager
import android.net.Network

val Paper = Color(0xff17181c)
val Panel = Color(0xff25262b)
val Orange = Color(0xffff9966)
val Muted = Color(0xffc5bec1)
private val readexColors = darkColorScheme(primary=Orange,onPrimary=Color(0xff27160d),background=Paper,surface=Panel)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme=readexColors) {
            Surface(color=Paper,contentColor=Color.White) { App() }
        } }
    }
}

sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Ready<T>(val value:T):Load<T>
    data class Failed(val message:String):Load<Nothing>
}

@Composable
fun <T> load(vararg keys:Any, fetch:suspend ()->T): Load<T> {
    var result by remember(*keys) { mutableStateOf<Load<T>>(Load.Busy) }
    LaunchedEffect(*keys) {
        result=try { Load.Ready(fetch()) } catch(e:CancellationException){throw e}
        catch(e:Exception){ Load.Failed(e.localizedMessage ?: "Please check your connection.") }
    }
    return result
}

@Composable
fun Notice(message:String, action:(()->Unit)?=null) {
    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(message,color=Muted)
        if(action!=null) OutlinedButton(onClick=action){Text("Retry")}
    }
}

@Composable
private fun App() {
    val context=LocalContext.current
    val repo=remember {AccountRepo.get(context)}
    val owner by repo.identity.collectAsState()
    val scope=rememberCoroutineScope()
    var initialized by remember { mutableStateOf(false) }
    var sessionError by remember {mutableStateOf("")}
    LaunchedEffect(Unit){
        try {repo.initialize()} catch(e:Exception){sessionError="Could not restore the saved session. Please reconnect."}
        initialized=true
    }
    DisposableEffect(owner){
        val manager=context.getSystemService(ConnectivityManager::class.java)
        val account=owner
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network) {
                if(account!=null) scope.launch {
                    try {repo.flush(account.id)} catch(e:CancellationException){throw e} catch(_:Exception){ }
                }
            }
        }
        if(account!=null) manager.registerDefaultNetworkCallback(callback)
        onDispose {if(account!=null) manager.unregisterNetworkCallback(callback)}
    }
    val prefs=remember { context.getSharedPreferences("reading", Context.MODE_PRIVATE) }
    var screen by rememberSaveable { mutableStateOf("Home") }
    var origin by rememberSaveable { mutableStateOf("Home") }
    var readerBack by rememberSaveable { mutableStateOf("Home") }
    var bookId by rememberSaveable { mutableStateOf("") }
    var bookTitle by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var chapterId by rememberSaveable { mutableStateOf("") }
    var chapterTitle by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var order by rememberSaveable { mutableStateOf("Popular") }
    var catalogLanguage by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("") }
    fun back() { screen=when(screen){"Reader"->readerBack;"Chapters"->origin;else->"Home"} }
    BackHandler(screen!="Home"){back()}
    if(screen=="Reader") {
        Reader(bookTitle,chapterId,chapterTitle,group,prefs,{
            val account=owner
            if(account!=null) scope.launch {
                try {
                    val manga=bookId.ifBlank { MangaDex.parentManga(chapterId) }
                    repo.queue(account.id,manga,bookTitle,chapter=chapterId)
                    prefs.edit().putString("lastMangaId",manga).apply()
                } catch(e:CancellationException){throw e}
                catch(e:Exception){
                    android.widget.Toast.makeText(context,"Could not save read marker. Please retry.",android.widget.Toast.LENGTH_LONG).show()
                    return@launch
                }
                back()
                try {repo.flush(account.id)} catch(e:CancellationException){throw e} catch(_:Exception){}
            } else back()
        },::back)
        return
    }
    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("Readex",fontFamily=FontFamily.Serif,fontSize=30.sp,color=Orange,modifier=Modifier.weight(1f))
            if(screen=="Chapters") TextButton(onClick=::back){Text("Back")}
            else listOf("Home","Explore","Library").forEach { tab->
                TextButton(onClick={ if(screen!=tab){screen=tab;offset=0} }){Text(tab,color=if(screen==tab) Orange else Muted)}
            }
        }
        if(screen=="Library"){
            if(sessionError.isNotBlank()&&owner==null) Text(sessionError,color=Orange)
            if(initialized) LibraryScreen(repo,owner){id,name->
                origin="Library";bookId=id;bookTitle=name;description="";screen="Chapters"
            }
            return@Column
        }
        if(screen=="Chapters") {
            ChapterList(bookId,bookTitle,description,repo,owner){ c->
                if(c.external.isNotBlank()) {
                    val uri=Uri.parse(c.external)
                    if(uri.scheme in listOf("https","http")) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri)) }
                            .onFailure { android.widget.Toast.makeText(context,"No browser available",android.widget.Toast.LENGTH_SHORT).show() }
                    }
                } else {
                    chapterId=c.id; chapterTitle=c.title+" · "+c.lang.uppercase(); group=c.group
                    prefs.edit().putString("lastId",c.id).putString("lastBook",bookTitle).putString("lastMangaId",bookId)
                        .putString("lastTitle",chapterTitle).putString("lastGroup",group).apply()
                    readerBack="Chapters";screen="Reader"
                }
            }
            return@Column
        }
        Text(if(screen=="Home") "Home" else "Explore",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
        if(screen=="Home"&&prefs.contains("lastId")) {
            Surface(color=Panel,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp).clickable {
                chapterId=prefs.getString("lastId","").orEmpty()
                bookId=prefs.getString("lastMangaId","").orEmpty()
                bookTitle=prefs.getString("lastBook","").orEmpty()
                chapterTitle=prefs.getString("lastTitle","").orEmpty()
                group=prefs.getString("lastGroup","").orEmpty()
                readerBack="Home";screen="Reader"
            }){
                Column(Modifier.padding(12.dp)){
                    Text("Continue reading",color=Orange,fontSize=12.sp)
                    Text(prefs.getString("lastBook","").orEmpty(),fontWeight=FontWeight.Bold)
                    Text(prefs.getString("lastTitle","").orEmpty()+" · Page "+(prefs.getInt("page:"+prefs.getString("lastId",""),0)+1),color=Muted,fontSize=13.sp)
                }
            }
        }
        val keyboard=LocalSoftwareKeyboardController.current
        fun submit(){search=query.trim();offset=0;screen="Explore";keyboard?.hide()}
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(query,{query=it},singleLine=true,placeholder={Text("Search manga")},modifier=Modifier.weight(1f),
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={submit()}))
            Button(onClick=::submit){Text("Search")}
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("Popular","Recently updated").forEach { label->
                FilterChip(selected=order==label&&(screen=="Home"||search.isBlank()),onClick={order=label;offset=0;query="";search=""},label={Text(label)})
            }
        }
        val term=if(screen=="Home") "" else search
        val languageFilter=if(screen=="Explore") catalogLanguage else ""
        val genreFilter=if(screen=="Explore") genre else ""
        if(screen=="Explore"){
            var tagRetry by remember { mutableIntStateOf(0) }
            val tags=load(tagRetry){MangaDex.genres()}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ChoiceMenu("All languages",MangaDex.langs.toList(),catalogLanguage){catalogLanguage=it;offset=0}
                when(tags){
                    is Load.Ready->ChoiceMenu("All genres",tags.value,genre){genre=it;offset=0}
                    is Load.Failed->TextButton({tagRetry++}){Text("Retry genres")}
                    Load.Busy->Text("Loading genres…",color=Muted)
                }
            }
        }
        var retry by remember { mutableIntStateOf(0) }
        when(val r=load(term,order,offset,languageFilter,genreFilter,retry){MangaDex.books(term,order=="Recently updated",offset,languageFilter,genreFilter)}) {
            Load.Busy->LinearProgressIndicator(Modifier.fillMaxWidth())
            is Load.Failed->Notice(r.message){retry++}
            is Load.Ready->{
                val (books,more)=r.value
                if(books.isEmpty()) Notice("No matching titles.")
                key(term,order,offset) {
                    LazyVerticalGrid(GridCells.Adaptive(135.dp),Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        items(books,key={it.id}) { b-> Column(Modifier.clickable {
                            origin=screen;bookId=b.id;bookTitle=b.title;description=b.description;screen="Chapters"
                        }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(9.dp)).background(Panel),contentAlignment=Alignment.Center) {
                                val art=load(b.cover){if(b.cover.isBlank()) null else MangaDex.image(b.cover,false)}
                                val bitmap=(art as? Load.Ready)?.value?.bitmap
                                if(bitmap!=null) Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                                else Text(b.title.take(1),color=Orange,fontSize=36.sp)
                            }
                            Text(b.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,modifier=Modifier.padding(top=4.dp))
                        } }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={offset=(offset-16).coerceAtLeast(0)},enabled=offset>0){Text("Previous")}
                    Text("MangaDex · "+(offset/16+1),fontSize=12.sp,color=Muted)
                    TextButton(onClick={offset+=16},enabled=more){Text("Next")}
                }
            }
        }
    }
}

@Composable
internal fun ChoiceMenu(all:String, values:List<Pair<String,String>>, selected:String, change:(String)->Unit){
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({expanded=true}) { Text(values.firstOrNull { it.first==selected }?.second?:all) }
        DropdownMenu(expanded,{expanded=false},modifier=Modifier.heightIn(max=340.dp)){
            (listOf("" to all)+values).forEach { (key,label)->
                DropdownMenuItem(text={Text(label)},onClick={change(key);expanded=false})
            }
        }
    }
}

@Composable
private fun ChapterList(bookId:String,title:String,description:String,repo:AccountRepo,owner:Identity?,open:(Chapter)->Unit) {
    var lang by rememberSaveable(bookId){mutableStateOf("")}
    var offset by rememberSaveable(bookId){mutableIntStateOf(0)}
    var retry by remember { mutableIntStateOf(0) }
    val revision by repo.revision.collectAsState()
    val scope=rememberCoroutineScope()
    var message by remember(bookId,owner){mutableStateOf("")}
    val markers=load(bookId,owner?.id.orEmpty(),revision){owner?.let {repo.markers(it.id,bookId)}?:emptySet()}
    val read=(markers as? Load.Ready)?.value.orEmpty()
    LaunchedEffect(bookId,owner,retry){
        if(owner!=null) try {repo.fetchMarkers(owner.id,bookId)}
        catch(e:CancellationException){throw e}
        catch(_:Exception){message="Showing locally saved read markers."}
    }
    fun edit(status:String?=null,chapter:String?=null,isRead:Boolean=true){
        if(owner==null)return
        scope.launch {
            try{
                repo.queue(owner.id,bookId,title,status,chapter,isRead)
                message="Saved on this device."
                repo.flush(owner.id);message="Synced with MangaDex."
            } catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.localizedMessage?:"Sync pending."}
        }
    }
    Column(Modifier.fillMaxSize()) {
        Text(title,style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(owner!=null){
            val local=load(owner.id,bookId,revision){repo.library(owner.id)}
            val status=(local as? Load.Ready)?.value?.status?.get(bookId).orEmpty()
            ChoiceMenu("No reading status",statuses.toList(),status){edit(status=it)}
            if(message.isNotBlank())Text(message,color=Muted,fontSize=12.sp)
        }
        var synopsis by remember { mutableStateOf(false) }
        if(description.isNotBlank()){
            TextButton({synopsis=true}){Text("Synopsis")}
            if(synopsis) AlertDialog(onDismissRequest={synopsis=false},title={Text(title)},text={
                Text(description,Modifier.verticalScroll(rememberScrollState()))
            },confirmButton={TextButton({synopsis=false}){Text("Close")}})
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            (listOf("" to "All")+MangaDex.langs.map { it.key to it.value }).forEach { (id,label)->
                FilterChip(selected=id==lang,onClick={lang=id;offset=0},label={Text(label)})
            }
        }
        when(val r=load(bookId,lang,offset,retry){MangaDex.chapters(bookId,lang,offset)}) {
            Load.Busy->LinearProgressIndicator(Modifier.fillMaxWidth())
            is Load.Failed->Notice(r.message){retry++}
            is Load.Ready->{
                val (chapters,more)=r.value
                if(chapters.isEmpty()) Notice("No available chapters in these languages.")
                key(lang,offset) { LazyColumn(Modifier.weight(1f)) {
                    items(chapters,key={it.id}) { c->
                        Column(Modifier.fillMaxWidth().clickable { open(c) }.padding(vertical=12.dp)){
                            Text(c.title,fontWeight=FontWeight.Bold)
                            Text(listOfNotNull(MangaDex.langs[c.lang]?:c.lang,c.group,if(c.external.isNotBlank()) "External reader" else null).joinToString(" · "),color=Muted,fontSize=13.sp)
                            if(owner!=null) TextButton({edit(chapter=c.id,isRead=c.id !in read)}){
                                Text(if(c.id in read)"Read ✓ · Mark unread" else "Mark read")
                            }
                        }
                        HorizontalDivider()
                    }
                } }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={offset=(offset-40).coerceAtLeast(0)},enabled=offset>0){Text("Previous")}
                    Text("MangaDex",color=Muted,fontSize=12.sp)
                    TextButton(onClick={offset+=40},enabled=more){Text("Next")}
                }
            }
        }
    }
}

