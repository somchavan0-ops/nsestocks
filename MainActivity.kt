package com.example.nsestocks

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Stock(val symbol: String, val name: String, val price: Double, val changePct: Double)

// Fetch one NSE stock from Yahoo Finance (".NS" = NSE)
fun fetchStock(symbol: String): Stock? = try {
    val url = URL("https://query1.finance.yahoo.com/v8/finance/chart/$symbol.NS?interval=1d&range=1d")
    val c = url.openConnection() as HttpURLConnection
    c.setRequestProperty("User-Agent", "Mozilla/5.0")
    c.connectTimeout = 8000; c.readTimeout = 8000
    val meta = JSONObject(c.inputStream.bufferedReader().readText())
        .getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
    val price = meta.getDouble("regularMarketPrice")
    val prev = meta.optDouble("chartPreviousClose", price)
    Stock(symbol, meta.optString("longName", meta.optString("shortName", symbol)),
        price, if (prev != 0.0) (price - prev) / prev * 100 else 0.0)
} catch (e: Exception) { null }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("watch", Context.MODE_PRIVATE)
        setContent { MaterialTheme { App(prefs) } }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun App(prefs: android.content.SharedPreferences) {
    val symbols = remember {
        mutableStateListOf<String>().apply {
            addAll((prefs.getString("list", "RELIANCE,TCS,INFY,HDFCBANK,ITC") ?: "").split(",").filter { it.isNotBlank() })
        }
    }
    val stocks = remember { mutableStateMapOf<String, Stock>() }
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        status = "Updating…"
        val results = withContext(Dispatchers.IO) { symbols.toList().map { s -> async { fetchStock(s) } }.awaitAll() }
        results.filterNotNull().forEach { stocks[it.symbol] = it }
        status = if (results.any { it == null }) "Some symbols failed" else "Updated"
    }

    LaunchedEffect(symbols.size) { refresh() }
    LaunchedEffect(Unit) { while (true) { delay(30_000); refresh() } } // auto refresh

    Scaffold(topBar = { TopAppBar(title = { Text("NSE Stocks") }) }) { pad ->
        Column(Modifier.padding(pad).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it.uppercase().trim() }, Modifier.weight(1f),
                    label = { Text("Add symbol (e.g. SBIN)") }, singleLine = true)
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (input.isNotBlank() && input !in symbols) {
                        symbols.add(input); prefs.edit().putString("list", symbols.joinToString(",")).apply()
                    }
                    input = ""
                }) { Text("Add") }
            }
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(top = 8.dp),
                label = { Text("Search my list") }, singleLine = true)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(status, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { scope.launch { refresh() } }) { Text("Refresh") }
            }
            LazyColumn {
                items(symbols.filter { it.contains(search, true) || stocks[it]?.name?.contains(search, true) == true }, key = { it }) { s ->
                    val st = stocks[s]
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .combinedClickable(onClick = {}, onLongClick = {
                            symbols.remove(s); prefs.edit().putString("list", symbols.joinToString(",")).apply()
                        })) {
                        Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(s, fontWeight = FontWeight.Bold)
                                Text(st?.name ?: "Loading…", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                            if (st != null) Column(horizontalAlignment = Alignment.End) {
                                Text("₹%.2f".format(st.price), fontWeight = FontWeight.Bold)
                                Text("%+.2f%%".format(st.changePct),
                                    color = if (st.changePct >= 0) Color(0xFF1B8A3A) else Color(0xFFC62828))
                            }
                        }
                    }
                }
            }
            Text("Long-press a stock to remove it.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
