package com.syncrow.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.syncrow.BuildConfig
import com.syncrow.ui.workout.WorkoutViewModel

/** Shows the Google account picker whenever a profile needs its own cloud identity. */
@Composable
fun ProfileSignInHost(viewModel: WorkoutViewModel) {
  val request by viewModel.signInRequest.collectAsState()
  val context = LocalContext.current
  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      try {
        val account =
          GoogleSignIn.getSignedInAccountFromIntent(result.data).getResult(ApiException::class.java)
        viewModel.completeProfileSignIn(account.idToken)
      } catch (e: ApiException) {
        viewModel.completeProfileSignIn(null)
      }
    }

  LaunchedEffect(request) {
    if (request == null) return@LaunchedEffect
    if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) {
      viewModel.cancelProfileSignIn()
      return@LaunchedEffect
    }
    val options =
      GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
        .requestIdToken(BuildConfig.GOOGLE_WEB_CLIENT_ID)
        .requestEmail()
        .build()
    val client = GoogleSignIn.getClient(context, options)
    // Sign out of the cached account first so the picker always lets the user choose.
    client.signOut().addOnCompleteListener { launcher.launch(client.signInIntent) }
  }
}
