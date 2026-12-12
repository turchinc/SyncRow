package com.syncrow.ui.training

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.syncrow.R
import com.syncrow.data.db.TrainingPlan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingListScreen(
  viewModel: TrainingViewModel,
  onNavigateToEditor: (Long) -> Unit,
  onStartWorkout: (Long) -> Unit,
  onBack: () -> Unit
) {
  val planSummaries by viewModel.filteredPlans.collectAsState(initial = emptyList())
  val sortOrder by viewModel.sortOrder.collectAsState()
  val filterDifficulty by viewModel.filterDifficulty.collectAsState()
  val archivedPlans by viewModel.archivedPlans.collectAsState(initial = emptyList())
  val duplicateCount by viewModel.duplicatePlanCount.collectAsState(initial = 0)

  var planToDelete by remember { mutableStateOf<TrainingPlan?>(null) }
  var showArchived by remember { mutableStateOf(false) }
  var showDedupe by remember { mutableStateOf(false) }

  // Launcher for importing JSON file
  val importLauncher =
    rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocument()) { uri: Uri?
      ->
      uri?.let { viewModel.importPlan(it) }
    }

  if (planToDelete != null) {
    AlertDialog(
      onDismissRequest = { planToDelete = null },
      title = { Text(stringResource(R.string.dialog_delete_plan_title)) },
      text = { Text(stringResource(R.string.dialog_delete_plan_message)) },
      confirmButton = {
        TextButton(
          onClick = {
            planToDelete?.let { viewModel.deletePlan(it) }
            planToDelete = null
          },
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
        ) {
          Text(stringResource(R.string.btn_delete))
        }
      },
      dismissButton = {
        TextButton(onClick = { planToDelete = null }) { Text(stringResource(R.string.btn_cancel)) }
      }
    )
  }

  if (showDedupe) {
    AlertDialog(
      onDismissRequest = { showDedupe = false },
      title = { Text(stringResource(R.string.dedupe_plans_title)) },
      text = { Text(stringResource(R.string.dedupe_plans_message, duplicateCount)) },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.removeDuplicatePlans()
            showDedupe = false
          }
        ) {
          Text(stringResource(R.string.dedupe_plans_confirm))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDedupe = false }) { Text(stringResource(R.string.btn_cancel)) }
      }
    )
  }

  if (showArchived) {
    AlertDialog(
      onDismissRequest = { showArchived = false },
      title = { Text(stringResource(R.string.removed_plans_title)) },
      text = {
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
          archivedPlans.forEach { archived ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(archived.name, modifier = Modifier.weight(1f))
              TextButton(onClick = { viewModel.restoreArchivedPlan(archived.id) }) {
                Text(stringResource(R.string.restore_removed_plan))
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showArchived = false }) { Text(stringResource(R.string.btn_cancel)) }
      }
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.title_training_plans)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(
              Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_back)
            )
          }
        },
        actions = {
          if (duplicateCount > 0) {
            IconButton(onClick = { showDedupe = true }) {
              Icon(Icons.Default.DeleteSweep, stringResource(R.string.dedupe_plans_title))
            }
          }
          if (archivedPlans.isNotEmpty()) {
            IconButton(onClick = { showArchived = true }) {
              Icon(Icons.Default.Restore, stringResource(R.string.removed_plans_title))
            }
          }
          // Import Button
          IconButton(onClick = { importLauncher.launch(arrayOf("application/json")) }) {
            Icon(Icons.Default.Download, stringResource(R.string.cd_import_plan))
          }

          if (sortOrder != "Difficulty (Beginner-Advanced)" || filterDifficulty != "All") {
            IconButton(onClick = { viewModel.resetFilters() }) {
              Icon(Icons.Default.Clear, stringResource(R.string.cd_reset_filters))
            }
          }
          SortMenu(currentSort = sortOrder, onSortSelected = { viewModel.setSortOrder(it) })
          FilterMenu(
            currentFilter = filterDifficulty,
            onFilterSelected = { viewModel.setFilterDifficulty(it) }
          )
        }
      )
    },
    floatingActionButton = {
      FloatingActionButton(
        onClick = {
          viewModel.createNewPlan()
          onNavigateToEditor(0)
        }
      ) {
        Icon(Icons.Default.Add, stringResource(R.string.cd_create_plan))
      }
    }
  ) { padding ->
    if (planSummaries.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.label_no_plans))
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        items(planSummaries, key = { it.plan.id }) { summary ->
          TrainingPlanItem(
            plan = summary.plan,
            totalDurationSeconds = summary.totalDurationSeconds,
            onClick = {
              viewModel.loadPlanForEditing(summary.plan.id)
              onNavigateToEditor(summary.plan.id)
            },
            onStart = { onStartWorkout(summary.plan.id) },
            onFavorite = { viewModel.toggleFavorite(summary.plan) },
            onDelete = { planToDelete = summary.plan },
            onCopy = { viewModel.copyPlan(summary.plan.id) },
            onShare = { viewModel.sharePlan(summary.plan.id) }
          )
        }
      }
    }
  }
}

@Composable
fun SortMenu(currentSort: String, onSortSelected: (String) -> Unit) {
  var expanded by remember { mutableStateOf(false) }

  // Map of ViewModel Key -> Resource ID
  val sortOptions =
    listOf(
      "Difficulty (Beginner-Advanced)" to R.string.sort_difficulty_asc,
      "Difficulty (Advanced-Beginner)" to R.string.sort_difficulty_desc,
      "Name" to R.string.sort_name,
      "Intensity" to R.string.sort_intensity,
      "Created Date" to R.string.sort_date,
      "Total Duration" to R.string.sort_duration_desc,
      "Total Duration (Shortest)" to R.string.sort_duration_asc
    )

  IconButton(onClick = { expanded = true }) {
    Icon(Icons.Default.Sort, stringResource(R.string.cd_sort))
  }
  DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
    sortOptions.forEach { (key, resId) ->
      DropdownMenuItem(
        text = { Text(stringResource(resId)) },
        onClick = {
          onSortSelected(key)
          expanded = false
        },
        trailingIcon = {
          if (key == currentSort) {
            // Checkmark could go here
          }
        }
      )
    }
  }
}

@Composable
fun FilterMenu(currentFilter: String, onFilterSelected: (String) -> Unit) {
  var expanded by remember { mutableStateOf(false) }

  // Map of ViewModel Key -> Resource ID
  val filterOptions =
    listOf(
      "All" to R.string.filter_all,
      "Favorites" to R.string.filter_favorites,
      "Beginner" to R.string.difficulty_beginner,
      "Intermediate" to R.string.difficulty_intermediate,
      "Advanced" to R.string.difficulty_advanced
    )

  IconButton(onClick = { expanded = true }) {
    Icon(Icons.Default.FilterList, stringResource(R.string.cd_filter))
  }
  DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
    filterOptions.forEach { (key, resId) ->
      DropdownMenuItem(
        text = { Text(stringResource(resId)) },
        onClick = {
          onFilterSelected(key)
          expanded = false
        },
        trailingIcon = {
          if (key == currentFilter) {
            // Checkmark could go here
          }
        }
      )
    }
  }
}

@Composable
fun TrainingPlanItem(
  plan: TrainingPlan,
  totalDurationSeconds: Int,
  onClick: () -> Unit,
  onStart: () -> Unit,
  onFavorite: () -> Unit,
  onDelete: () -> Unit,
  onCopy: () -> Unit,
  onShare: () -> Unit
) {
  Card(
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(plan.name, style = MaterialTheme.typography.titleMedium)
          // Duration Display
          val durationText =
            if (totalDurationSeconds > 0) {
              val mins = totalDurationSeconds / 60
              val secs = totalDurationSeconds % 60
              "~ %d:%02d min".format(mins, secs)
            } else {
              "Distance Based"
            }
          Text(
            durationText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
          )
        }
        IconButton(onClick = onFavorite) {
          Icon(
            if (plan.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = stringResource(R.string.cd_favorite),
            tint = if (plan.isFavorite) Color.Red else MaterialTheme.colorScheme.onSurface
          )
        }
      }
      Text(plan.description, style = MaterialTheme.typography.bodyMedium)
      Spacer(modifier = Modifier.height(8.dp))
      Row {
        // Map DB values to Localized strings
        val diffString =
          when (plan.difficulty) {
            "Beginner" -> stringResource(R.string.difficulty_beginner)
            "Intermediate" -> stringResource(R.string.difficulty_intermediate)
            "Advanced" -> stringResource(R.string.difficulty_advanced)
            else -> plan.difficulty
          }
        val intensityString =
          when (plan.intensity) {
            "Low" -> stringResource(R.string.intensity_low)
            "Medium" -> stringResource(R.string.intensity_medium)
            "Hard" -> stringResource(R.string.intensity_hard)
            else -> plan.intensity
          }

        Badge(text = diffString)
        Spacer(modifier = Modifier.width(8.dp))
        Badge(text = intensityString)
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        // Play Button
        IconButton(onClick = onStart) {
          Icon(Icons.Default.PlayArrow, "Start Workout", tint = MaterialTheme.colorScheme.primary)
        }
        IconButton(onClick = onShare) {
          Icon(Icons.Default.Share, stringResource(R.string.cd_share_plan))
        }
        IconButton(onClick = onCopy) {
          Icon(Icons.Default.ContentCopy, stringResource(R.string.cd_copy))
        }
        IconButton(onClick = onDelete) {
          Icon(Icons.Default.Delete, stringResource(R.string.cd_delete))
        }
      }
    }
  }
}

@Composable
fun Badge(text: String) {
  Surface(
    color = MaterialTheme.colorScheme.secondaryContainer,
    shape = MaterialTheme.shapes.small
  ) {
    Text(
      text = text,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSecondaryContainer
    )
  }
}
