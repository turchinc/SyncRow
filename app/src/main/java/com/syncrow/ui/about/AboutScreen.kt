package com.syncrow.ui.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.syncrow.BuildConfig
import com.syncrow.R
import com.syncrow.data.AnalyticsConsent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, consent: AnalyticsConsent) {
  val statsEnabled by consent.enabled.collectAsState()
  val context = LocalContext.current
  val homepageUrl = "https://syncrow.ing"
  val githubUrl = "https://github.com/turchinc/syncrow"

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.title_about)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.cd_back))
          }
        }
      )
    }
  ) { padding ->
    Column(
      modifier =
        Modifier.fillMaxSize()
          .padding(padding)
          .padding(24.dp)
          .verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Image(
        painter = painterResource(id = R.drawable.logo),
        contentDescription = "SyncRow Logo",
        modifier = Modifier.size(120.dp)
      )

      Spacer(modifier = Modifier.height(16.dp))

      Text(
        text = stringResource(R.string.app_name),
        fontSize = 32.sp,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.primary
      )

      Text(
        text = stringResource(R.string.label_version, BuildConfig.VERSION_NAME),
        fontSize = 14.sp,
        color = Color.Gray
      )

      Spacer(modifier = Modifier.height(32.dp))

      Text(
        text = stringResource(R.string.about_description),
        fontSize = 16.sp,
        textAlign = TextAlign.Center,
        lineHeight = 24.sp
      )

      Spacer(modifier = Modifier.height(32.dp))

      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
          Text(stringResource(R.string.analytics_title), fontWeight = FontWeight.Bold)
          Text(stringResource(R.string.analytics_detail), fontSize = 12.sp, color = Color.Gray)
        }
        Switch(checked = statsEnabled, onCheckedChange = { consent.setConsent(it) })
      }

      Spacer(modifier = Modifier.height(32.dp))

      Button(
        onClick = {
          val intent = Intent(Intent.ACTION_VIEW, Uri.parse(homepageUrl))
          context.startActivity(intent)
        },
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(stringResource(R.string.btn_visit_homepage))
      }

      Spacer(modifier = Modifier.height(16.dp))

      OutlinedButton(
        onClick = {
          val intent = Intent(Intent.ACTION_VIEW, Uri.parse(githubUrl))
          context.startActivity(intent)
        },
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(stringResource(R.string.btn_visit_github))
      }

      Spacer(modifier = Modifier.height(32.dp))

      Text(text = "© 2026 SyncRow contributors", fontSize = 12.sp, color = Color.Gray)
    }
  }
}
