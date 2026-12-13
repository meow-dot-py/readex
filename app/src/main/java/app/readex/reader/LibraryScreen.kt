package app.readex.reader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LibraryScreen(repo:AccountRepo,owner:Identity?,open:(String,String)->Unit){
    val scope=rememberCoroutineScope()
    var busy by remember(owner){mutableStateOf(false)}
    var error by remember(owner){mutableStateOf("")}
    if(owner==null){
        LoginForm(repo)
        return
    }
    var refresh by remember {mutableIntStateOf(0)}
    val revision by repo.revision.collectAsState()
    val local=load(owner.id,revision){repo.library(owner.id)}
    var filter by rememberSaveable(owner.id){mutableStateOf("")}
    var list by rememberSaveable(owner.id){mutableStateOf("")}
    var tab by rememberSaveable(owner.id){mutableStateOf("Status")}
    LaunchedEffect(owner.id,refresh){
        busy=true;error=""
        try { repo.downloadLibrary(owner.id) }
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=e.localizedMessage?:"Sync failed."}
        finally {busy=false}
    }
    Text("Library",style=MaterialTheme.typography.headlineLarge)
    Text(owner.name,color=Orange)
    Row {
        TextButton({refresh++},enabled=!busy){Text("Sync")}
        TextButton({scope.launch { repo.logout() }}){Text("Disconnect")}
    }
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank()) Text(error,color=Muted)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        listOf("Status","Following","My lists").forEach { FilterChip(tab==it,{tab=it;list=""},label={Text(it)}) }
    }
    if(local is Load.Failed){Notice(local.message);return}
    val view=(local as? Load.Ready)?.value?:return
    if(view.pending>0) Text("${view.pending} changes waiting to sync",color=Orange)
    if(tab=="My lists"&&list.isEmpty()){
        if(view.lists.isEmpty()&&!busy) Notice("No custom lists.")
        LazyColumn { items(view.lists,key={it.id}){ l->
            ListItem(headlineContent={Text(l.name)},supportingContent={Text(l.visibility+" · "+l.members.count { it in view.titles }+" titles")},
                modifier=Modifier.clickable { list=l.id })
        } }
        return
    }
    val ids=when(tab){
        "Status"->{ChoiceMenu("All statuses",statuses.toList(),filter){filter=it}
            view.status.filterValues { filter.isEmpty()||it==filter }.keys.toList()}
        "Following"->view.follows.toList()
        else->{val l=view.lists.find {it.id==list}
            TextButton({list=""}){Text("‹ My lists · "+(l?.name?:"List"))};l?.members.orEmpty()}
    }.filter { it in view.titles }.distinct().sortedBy { view.titles[it]?.lowercase() }
    if(ids.isEmpty()&&!busy) Notice("No titles in this view.")
    LazyColumn { items(ids,key={it}){ id->
        ListItem(headlineContent={Text(view.titles.getValue(id))},supportingContent={Text(statuses[view.status[id]]?:"MangaDex")},
            modifier=Modifier.clickable {open(id,view.titles.getValue(id))})
        HorizontalDivider()
    } }
}

@Composable
private fun LoginForm(repo:AccountRepo){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var username by remember {mutableStateOf("")}
    var password by remember {mutableStateOf("")}
    var client by remember {mutableStateOf("")}
    var secret by remember {mutableStateOf("")}
    var otp by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    DisposableEffect(Unit){
        val w=(ctx as Activity).window
        w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)}
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Connect MangaDex",style=MaterialTheme.typography.headlineMedium)
        Text("Use your MangaDex account and an approved personal API client.",color=Muted)
        TextButton({ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://mangadex.org/settings")))}){Text("Open MangaDex settings")}
        OutlinedTextField(username,{username=it},label={Text("MangaDex username")},singleLine=true,modifier=Modifier.fillMaxWidth())
        SecretField("Password",password){password=it}
        OutlinedTextField(client,{client=it},label={Text("Personal client ID")},singleLine=true,modifier=Modifier.fillMaxWidth())
        SecretField("Personal client secret",secret){secret=it}
        SecretField("Two-factor code (if enabled)",otp){otp=it}
        if(error.isNotBlank()) Text(error,color=Orange)
        Button(onClick={
            busy=true;error=""
            scope.launch {
                try {repo.login(client.trim(),secret.trim(),username.trim(),password,otp.trim())}
                catch(e:CancellationException){throw e}
                catch(e:Exception){error=e.localizedMessage?:"Could not connect."}
                finally {password="";otp="";busy=false}
            }
        },enabled=!busy&&listOf(username,password,client,secret).all {it.isNotBlank()} ){
            Text(if(busy)"Connecting…" else "Connect")
        }
    }
}

@Composable
private fun SecretField(label:String,value:String,change:(String)->Unit){
    OutlinedTextField(value,change,label={Text(label)},singleLine=true,visualTransformation=PasswordVisualTransformation(),
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),modifier=Modifier.fillMaxWidth())
}

