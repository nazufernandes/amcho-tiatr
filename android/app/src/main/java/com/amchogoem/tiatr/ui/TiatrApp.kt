package com.amchogoem.tiatr.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.amchogoem.tiatr.R
import com.amchogoem.tiatr.data.ScheduleResult
import com.amchogoem.tiatr.data.ShowStatus
import com.amchogoem.tiatr.data.TiatrRepository
import com.amchogoem.tiatr.model.TiatrShow
import com.amchogoem.tiatr.reminder.ShowReminderWorker
import com.amchogoem.tiatr.ui.theme.StageGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TiatrApp(
    isDarkMode: Boolean,
    onToggleDarkMode: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var result by remember { mutableStateOf<ScheduleResult?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedMonth by remember { mutableStateOf<String?>(null) }
    var selectedVenue by remember { mutableStateOf<String?>("Pai Hall") }
    var venueMenuExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedShow by remember { mutableStateOf<TiatrShow?>(null) }
    var showEarlierEnded by remember { mutableStateOf(false) }
    var remindedKeys by remember { mutableStateOf(TiatrRepository.getRemindedKeys(context)) }
    var pendingReminderShow by remember { mutableStateOf<TiatrShow?>(null) }

    fun toggleReminder(show: TiatrShow) {
        val key = ShowReminderWorker.uniqueKey(show)
        val currentlySet = key in remindedKeys
        if (currentlySet) {
            ShowReminderWorker.cancel(context, show)
            TiatrRepository.setRemindedKey(context, key, false)
            remindedKeys = TiatrRepository.getRemindedKeys(context)
            scope.launch { snackbarHostState.showSnackbar("Reminder cancelled for ${show.title}") }
        } else {
            val scheduled = ShowReminderWorker.schedule(context, show)
            if (scheduled) {
                TiatrRepository.setRemindedKey(context, key, true)
                remindedKeys = TiatrRepository.getRemindedKeys(context)
                scope.launch { snackbarHostState.showSnackbar("Reminder set 2h before ${show.title}") }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val show = pendingReminderShow
        pendingReminderShow = null
        if (granted && show != null) {
            toggleReminder(show)
        } else if (!granted) {
            scope.launch { snackbarHostState.showSnackbar("Enable notifications to set show reminders") }
        }
    }

    fun onBellClicked(show: TiatrShow) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                pendingReminderShow = show
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        toggleReminder(show)
    }

    suspend fun loadData(userInitiated: Boolean = false) {
        val prevGeneratedAt = result?.schedule?.generatedAt
        isLoading = true
        val fetched = withContext(Dispatchers.IO) {
            TiatrRepository.fetchSchedule(context)
        }
        result = fetched
        isLoading = false
        if (userInitiated) {
            val msg = when {
                !fetched.fromRemoteApi -> "Couldn't reach server — showing cached listing"
                prevGeneratedAt != null && fetched.schedule.generatedAt == prevGeneratedAt ->
                    "Listing is up to date"
                else -> "Listing updated (${fetched.schedule.shows.size} shows)"
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        loadData(userInitiated = false)
    }

    val schedule = result?.schedule
    val venueOptions = remember(schedule) {
        val preferredOrder = listOf("Pai Hall", "GVN Margao", "Sanvordem", "Vasco", "Canacona")
        schedule?.shows.orEmpty()
            .map { it.shortVenueLabel() }
            .distinct()
            .sortedBy { label ->
                val idx = preferredOrder.indexOf(label)
                if (idx >= 0) idx else Int.MAX_VALUE
            }
    }

    val filteredShows = remember(schedule, selectedMonth, selectedVenue, searchQuery) {
        schedule?.shows.orEmpty().filter { show ->
            val matchesMonth = selectedMonth == null || show.yearMonth == selectedMonth
            val matchesVenue = selectedVenue == null || show.shortVenueLabel() == selectedVenue
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                show.title.lowercase().contains(q) ||
                (show.director?.lowercase()?.contains(q) == true) ||
                show.venue.lowercase().contains(q)
            matchesMonth && matchesVenue && matchesQuery
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.tiatr_logo),
                            contentDescription = "Amcho Tiatr Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Amcho Tiatr",
                                fontWeight = FontWeight.Bold
                            )
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { venueMenuExpanded = true }
                                        .padding(vertical = 1.dp)
                                ) {
                                    Text(
                                        text = selectedVenue ?: "All Venues",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Select Venue",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = venueMenuExpanded,
                                    onDismissRequest = { venueMenuExpanded = false }
                                ) {
                                    venueOptions.forEach { venueLabel ->
                                        DropdownMenuItem(
                                            text = { Text(venueLabel) },
                                            onClick = {
                                                selectedVenue = venueLabel
                                                venueMenuExpanded = false
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("All Venues") },
                                        onClick = {
                                            selectedVenue = null
                                            venueMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isLoading,
                        onClick = { scope.launch { loadData(userInitiated = true) } }
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh from API"
                            )
                        }
                    }
                    IconButton(onClick = onToggleDarkMode) {
                        Icon(
                            imageVector = if (isDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle theme"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search tiatr, director, or hall...") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            // Month Filter Chips (includes last month on days 1-3 if shows exist)
            val monthChips = remember(schedule) {
                TiatrRepository.visibleMonthChips(schedule)
            }
            val venueFilteredTotal = remember(schedule, selectedVenue) {
                schedule?.shows.orEmpty().count {
                    selectedVenue == null || it.shortVenueLabel() == selectedVenue
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedMonth == null,
                        onClick = { selectedMonth = null },
                        label = { Text("All ($venueFilteredTotal)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                items(monthChips) { month ->
                    val count = schedule?.shows?.count {
                        it.yearMonth == month && (selectedVenue == null || it.shortVenueLabel() == selectedVenue)
                    } ?: 0
                    FilterChip(
                        selected = selectedMonth == month,
                        onClick = {
                            selectedMonth = if (selectedMonth == month) null else month
                        },
                        label = { Text("${TiatrRepository.formatMonthChip(month)} ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            if (isLoading && schedule != null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            }

            when {
                isLoading && schedule == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                filteredShows.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No shows match your filter.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                else -> {
                    val ongoingOrTodayTomorrow = filteredShows.filter { show ->
                        val status = TiatrRepository.getShowStatus(show)
                        status == ShowStatus.ONGOING ||
                            (TiatrRepository.dayBadge(show.date) != null && status != ShowStatus.ENDED)
                    }
                    val otherPrimary = filteredShows.filter { show ->
                        val status = TiatrRepository.getShowStatus(show)
                        val isRecentOrUpcoming = status != ShowStatus.ENDED ||
                            TiatrRepository.isTodayOrYesterday(show.date)
                        isRecentOrUpcoming && show !in ongoingOrTodayTomorrow
                    }
                    val primaryShows = ongoingOrTodayTomorrow + otherPrimary
                    val earlierEndedShows = filteredShows.filter { show ->
                        TiatrRepository.getShowStatus(show) == ShowStatus.ENDED &&
                            !TiatrRepository.isTodayOrYesterday(show.date)
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(primaryShows, key = { "${it.title}_${it.date}_${it.time}_${it.venue}" }) { show ->
                            val isReminded = ShowReminderWorker.uniqueKey(show) in remindedKeys
                            TiatrListRow(
                                show = show,
                                isReminded = isReminded,
                                onToggleReminder = { onBellClicked(show) },
                                onClick = { selectedShow = show }
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 98.dp, end = 16.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            )
                        }

                        if (earlierEndedShows.isNotEmpty()) {
                            item(key = "earlier_ended_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showEarlierEnded = !showEarlierEnded }
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Earlier Ended Shows (${earlierEndedShows.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Icon(
                                        imageVector = if (showEarlierEnded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (showEarlierEnded) "Collapse" else "Expand",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (showEarlierEnded) {
                                items(earlierEndedShows, key = { "ended_${it.title}_${it.date}_${it.time}_${it.venue}" }) { show ->
                                    TiatrListRow(
                                        show = show,
                                        isReminded = false,
                                        onToggleReminder = {},
                                        onClick = { selectedShow = show }
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 98.dp, end = 16.dp),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedShow?.let { show ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedShow = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            TiatrDetailSheet(
                show = show,
                isReminded = ShowReminderWorker.uniqueKey(show) in remindedKeys,
                onToggleReminder = { onBellClicked(show) },
                onCall = { phone -> dialPhone(context, phone) },
                onOpenMaps = { openMaps(context, show.venue) },
                onShare = { shareShow(context, show) }
            )
        }
    }
}

@Composable
private fun rememberAsyncThumbnail(pathOrUrl: String?): Bitmap? {
    val context = LocalContext.current
    val state = produceState<Bitmap?>(initialValue = null, key1 = pathOrUrl) {
        value = withContext(Dispatchers.IO) {
            TiatrRepository.loadThumbnailBitmap(context, pathOrUrl)
        }
    }
    return state.value
}

@Composable
private fun TiatrListRow(
    show: TiatrShow,
    isReminded: Boolean,
    onToggleReminder: () -> Unit,
    onClick: () -> Unit
) {
    val bitmap = rememberAsyncThumbnail(show.thumbnailPath)
    val status = remember(show.date, show.time) { TiatrRepository.getShowStatus(show) }
    val elapsed = status == ShowStatus.ENDED
    val context = LocalContext.current
    var editablePhone by remember { mutableStateOf<String?>(null) }
    val ongoing = status == ShowStatus.ONGOING
    val badge = remember(show.date, status) {
        if (ongoing) "Ongoing • Chalu Asa" else TiatrRepository.dayBadge(show.date)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .alpha(if (elapsed) 0.45f else 1f)
            .background(
                if (badge != null && !elapsed) StageGold.copy(alpha = 0.08f) else Color.Transparent
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 70.dp, height = 92.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = show.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.TheaterComedy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }

            if (elapsed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "ENDED",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            if (badge != null && !elapsed) {
                Surface(
                    color = if (ongoing) MaterialTheme.colorScheme.primary else StageGold,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Text(
                        text = badge,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (ongoing) MaterialTheme.colorScheme.onPrimary else Color(0xFF1F1600)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    tint = if (elapsed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = buildString {
                        append(TiatrRepository.formatDisplayDate(show.date))
                        if (!show.time.isNullOrBlank()) append(" • ${show.time}")
                        if (elapsed) append(" (Ended)")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (elapsed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = show.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (show.verified) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = "Verified",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (!show.director.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = show.director,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = show.shortVenueLabel(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!elapsed) {
            IconButton(onClick = onToggleReminder) {
                Icon(
                    imageVector = if (isReminded) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                    contentDescription = if (isReminded) "Cancel reminder" else "Remind 2h before",
                    tint = if (isReminded) StageGold else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TiatrDetailSheet(
    show: TiatrShow,
    isReminded: Boolean,
    onToggleReminder: () -> Unit,
    onCall: (String) -> Unit,
    onOpenMaps: () -> Unit,
    onShare: () -> Unit
) {
    val bitmap = rememberAsyncThumbnail(show.thumbnailPath)
    val status = remember(show.date, show.time) { TiatrRepository.getShowStatus(show) }
    val elapsed = status == ShowStatus.ENDED
    val context = LocalContext.current
    var editablePhone by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = show.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        Text(
            text = show.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        if (!show.director.isNullOrBlank()) {
            Text(
                text = "Directed by ${show.director}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        DetailIconRow(Icons.Rounded.Schedule, "Date & Time", "${TiatrRepository.formatDisplayDate(show.date)} • ${show.time ?: "TBA"}")
        DetailIconRow(Icons.Rounded.LocationOn, "Venue", show.venue)
        if (!show.ticketInfo.isNullOrBlank()) {
            DetailIconRow(Icons.Rounded.ConfirmationNumber, "Tickets", show.ticketInfo)
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (status == ShowStatus.UPCOMING) {
            OutlinedButton(
                onClick = onToggleReminder,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Icon(
                    imageVector = if (isReminded) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                    contentDescription = null,
                    tint = if (isReminded) StageGold else MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isReminded) "Reminder Set (Tap to Cancel)" else "Remind Me 2 Hours Before")
            }
        }

        if (!elapsed) {
            show.phoneNumbers().forEach { phone ->
                Button(
                    onClick = { editablePhone = phone },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Call for Tickets ($phone)")
                }
            }
        }

        editablePhone?.let { phone ->
            AlertDialog(
                onDismissRequest = { editablePhone = null },
                icon = { Icon(Icons.Rounded.Call, contentDescription = null) },
                title = { Text("Verify Number") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = show.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }
                        Text(
                            text = "Please verify or edit the number from the poster before calling:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { editablePhone = it },
                            singleLine = true,
                            label = { Text("Phone number") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = phone.any { it.isDigit() },
                        onClick = {
                            editablePhone = null
                            dialPhone(context, phone)
                        }
                    ) {
                        Text("Call Now")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editablePhone = null }) {
                        Text("Cancel")
                    }
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onOpenMaps,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.LocationOn, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Maps")
            }
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Share")
            }
        }
    }
}

@Composable
private fun DetailIconRow(icon: ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier.padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun dialPhone(context: Context, phone: String) {
    val clean = phone.filter { it.isDigit() || it == '+' }
    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")))
}

private fun openMaps(context: Context, venue: String) {
    val uri = Uri.parse("geo:0,0?q=${Uri.encode(venue)}")
    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
}

private fun shareShow(context: Context, show: TiatrShow) {
    val text = buildString {
        append("${show.title}\n")
        if (!show.director.isNullOrBlank()) append("Director: ${show.director}\n")
        append("When: ${TiatrRepository.formatDisplayDate(show.date)}")
        if (!show.time.isNullOrBlank()) append(" at ${show.time}")
        append("\nWhere: ${show.venue}\n")
        if (!show.bookingPhone.isNullOrBlank()) append("Tickets: ${show.bookingPhone}")
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share Tiatr Show"))
}
