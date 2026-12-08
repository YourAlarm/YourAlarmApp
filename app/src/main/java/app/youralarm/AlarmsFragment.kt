package app.youralarm

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmWithPauses
import app.youralarm.data.AppDatabase
import app.youralarm.data.SettingsRepository
import app.youralarm.util.FileUtils
import app.youralarm.databinding.FragmentAlarmsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fragment that displays the list of configured alarms.
 * Provides actions to toggle, edit, or delete alarms.
 * Also allows creating new alarms of different types via a FloatingActionButton menu.
 */
class AlarmsFragment : Fragment() {

    private var _binding: FragmentAlarmsBinding? = null
    private val binding get() = _binding!!
    
    private lateinit var adapter: AlarmAdapter
    private val db by lazy { AppDatabase.getInstance(requireContext()) }
    private val settings by lazy { SettingsRepository(requireContext()) }
    private val scheduler by lazy { AlarmScheduler(requireContext()) }
    private var isFabMenuOpen = false
    private val refreshFlow = MutableStateFlow(System.currentTimeMillis())

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAlarmsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = AlarmAdapter(
            onToggle = { alarm, enabled ->
                binding.fab.shrink()
                lifecycleScope.launch {
                    val updatedAlarm = alarm.copy(isEnabled = enabled)
                    db.alarmDao().updateAlarm(updatedAlarm)
                    if (enabled) {
                        val scheduled = scheduler.scheduleNext(updatedAlarm)
                        if (scheduled) {
                            AlarmUtils.showNextEventToast(requireContext(), updatedAlarm, scheduler)
                        } else {
                            Toast.makeText(
                                requireContext(),
                                R.string.exact_alarm_permission_warning_title,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        scheduler.cancel(alarm)
                        AlarmUtils.showStatusToast(requireContext(), alarm, false)
                    }
                    BridgeDayCheckReceiver.scheduleNextCheck(requireContext())
                }
            },
            onEdit = { alarm ->
                startActivity(
                    Intent(requireContext(), EditAlarmActivity::class.java)
                        .putExtra(EditAlarmActivity.EXTRA_ALARM_ID, alarm.id)
                )
            },
            onDelete = { alarm ->
                binding.fab.shrink()
                lifecycleScope.launch {
                    scheduler.cancel(alarm)
                    db.alarmDao().deleteAlarm(alarm)
                    BridgeDayCheckReceiver.scheduleNextCheck(requireContext())
                }
            }
        )

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = adapter

        binding.fab.setOnClickListener {
            toggleFabMenu()
        }

        binding.fabScrim.setOnClickListener {
            if (isFabMenuOpen) {
                toggleFabMenu()
            }
        }

        binding.fabRecurring.setOnClickListener {
            toggleFabMenu()
            startActivity(
                Intent(requireContext(), EditAlarmActivity::class.java)
                    .putExtra(EditAlarmActivity.EXTRA_ALARM_TYPE, Alarm.TYPE_RECURRING)
            )
        }

        binding.fabOneTime.setOnClickListener {
            toggleFabMenu()
            startActivity(
                Intent(requireContext(), EditAlarmActivity::class.java)
                    .putExtra(EditAlarmActivity.EXTRA_ALARM_TYPE, Alarm.TYPE_ONETIME)
            )
        }

        binding.fabCustomSchedule.setOnClickListener {
            toggleFabMenu()
            startActivity(
                Intent(requireContext(), EditAlarmActivity::class.java)
                    .putExtra(EditAlarmActivity.EXTRA_ALARM_TYPE, Alarm.TYPE_CUSTOM_SCHEDULE)
            )
        }

        binding.fab.shrink()

        lifecycleScope.launch {
            combine(
                db.alarmDao().getAllAlarmsWithPauses(),
                settings.updates,
                refreshFlow
            ) { alarmsWithPauses, _, _ ->
                alarmsWithPauses
            }.collect { alarmsWithPauses ->
                val sortOrder = settings.sortOrder
                val showDisabledLast = settings.showDisabledLast

                val sortedAlarms = if (sortOrder == SettingsRepository.SORT_BY_NAME) {
                    alarmsWithPauses.sortedWith(
                        compareBy<AlarmWithPauses> { if (showDisabledLast) !it.alarm.isEnabled else false }
                            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.alarm.name.ifBlank { "zzz" } }
                    )
                } else {
                    alarmsWithPauses.map { it to (scheduler.computeNextTrigger(it.alarm) ?: Long.MAX_VALUE) }
                        .sortedWith(
                            compareBy<Pair<AlarmWithPauses, Long>> { if (showDisabledLast) !it.first.alarm.isEnabled else false }
                                .thenBy { it.second }
                        )
                        .map { it.first }
                }

                val context = requireContext()
                val uiModels = withContext(Dispatchers.IO) {
                    sortedAlarms.map { alarmWithPauses ->
                        AlarmAdapter.AlarmItem(
                            alarmWithPauses,
                            !alarmWithPauses.alarm.playSound || FileUtils.isUriAccessible(
                                context,
                                alarmWithPauses.alarm.soundUri
                            )
                        )
                    }
                }
                adapter.submitList(uiModels)
                binding.textEmpty.visibility = if (alarmsWithPauses.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshFlow.value = System.currentTimeMillis()
        if (isFabMenuOpen) {
            toggleFabMenu()
        }
    }

    private fun toggleFabMenu() {
        isFabMenuOpen = !isFabMenuOpen
        if (isFabMenuOpen) {
            binding.fabScrim.visibility = View.VISIBLE
            binding.fabRecurring.show()
            binding.fabOneTime.show()
            binding.fabCustomSchedule.show()
            binding.fab.setIconResource(R.drawable.ic_close)
            binding.fab.text = getString(R.string.cancel)
            binding.fab.extend()
        } else {
            binding.fabScrim.visibility = View.GONE
            binding.fabRecurring.hide()
            binding.fabOneTime.hide()
            binding.fabCustomSchedule.hide()
            binding.fab.setIconResource(android.R.drawable.ic_input_add)
            binding.fab.text = getString(R.string.add_alarm)
            binding.fab.shrink()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
