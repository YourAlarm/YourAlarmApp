package app.youralarm

import android.app.AlertDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.AppDatabase
import app.youralarm.data.SettingsRepository
import app.youralarm.data.Webhook
import app.youralarm.databinding.ActivityWebhooksBinding
import app.youralarm.databinding.DialogEditWebhookBinding
import app.youralarm.databinding.ItemWebhookBinding
import kotlinx.coroutines.launch

class WebhooksActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWebhooksBinding
    private val db by lazy { AppDatabase.getInstance(this) }
    private val settings by lazy { SettingsRepository(this) }
    private lateinit var webhookAdapter: WebhookAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityWebhooksBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom
            )
            insets
        }

        setupWebhookList()
        binding.btnAddWebhook.setOnClickListener { showEditWebhookDialog() }
    }

    private fun setupWebhookList() {
        webhookAdapter = WebhookAdapter(
            onTest = {
                Toast.makeText(this, R.string.testing_webhook, Toast.LENGTH_SHORT).show()
                WebhookWorker.triggerWebhooks(this, it.id.toString())
            },
            onEdit = { showEditWebhookDialog(it) },
            onDelete = { confirmDeleteWebhook(it) }
        )
        binding.recyclerWebhooks.layoutManager = LinearLayoutManager(this)
        binding.recyclerWebhooks.adapter = webhookAdapter

        lifecycleScope.launch {
            db.webhookDao().getAllWebhooks().collect { webhooks ->
                webhookAdapter.submitList(webhooks)
                binding.textNoWebhooks.isVisible = webhooks.isEmpty()
                updateBottomContentPadding()
            }
        }
    }

    private fun updateBottomContentPadding() {
        val defaultBottomPaddingPx = (16 * resources.displayMetrics.density).toInt()
        val fabHeight = maxOf(binding.btnAddWebhook.height, binding.btnAddWebhook.measuredHeight)

        val bottomPaddingPx = if (fabHeight == 0) {
            binding.btnAddWebhook.post { updateBottomContentPadding() }
            defaultBottomPaddingPx
        } else {
            val fabLayoutParams =
                binding.btnAddWebhook.layoutParams as? ViewGroup.MarginLayoutParams
            val fabBottomMargin = fabLayoutParams?.bottomMargin ?: 0
            defaultBottomPaddingPx + fabHeight + fabBottomMargin
        }

        binding.webhooksScrollView.getChildAt(0).updatePadding(bottom = bottomPaddingPx)
    }

    private fun showEditWebhookDialog(webhook: Webhook? = null) {
        val dialogBinding = DialogEditWebhookBinding.inflate(layoutInflater)
        val isEdit = webhook != null

        val methods = listOf("GET", "POST", "PUT")
        val methodAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, methods)
        methodAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        dialogBinding.spinnerWebhookMethod.adapter = methodAdapter

        if (webhook != null) {
            dialogBinding.editWebhookName.setText(webhook.name)
            dialogBinding.editWebhookUrl.setText(webhook.url)
            dialogBinding.spinnerWebhookMethod.setSelection(
                methods.indexOf(webhook.method).coerceAtLeast(0)
            )
            dialogBinding.editWebhookPayload.setText(webhook.payload)
            dialogBinding.switchUseAuth.isChecked = webhook.useBasicAuth
            dialogBinding.layoutAuth.isVisible = webhook.useBasicAuth
            dialogBinding.editWebhookUsername.setText(webhook.username)
            dialogBinding.editWebhookPassword.setText(webhook.password)
        }

        dialogBinding.layoutWebhookPayload.isVisible =
            dialogBinding.spinnerWebhookMethod.selectedItem.toString() != "GET"

        dialogBinding.spinnerWebhookMethod.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    dialogBinding.layoutWebhookPayload.isVisible = methods[position] != "GET"
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }

        dialogBinding.switchUseAuth.setOnCheckedChangeListener { _, isChecked ->
            dialogBinding.layoutAuth.isVisible = isChecked
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (isEdit) R.string.edit_webhook else R.string.add_webhook)
            .setView(dialogBinding.root)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = dialogBinding.editWebhookName.text.toString().trim()
            val url = dialogBinding.editWebhookUrl.text.toString().trim()
            val method = dialogBinding.spinnerWebhookMethod.selectedItem.toString()
            val payload = dialogBinding.editWebhookPayload.text.toString().trim()
            val useAuth = dialogBinding.switchUseAuth.isChecked
            val username = dialogBinding.editWebhookUsername.text.toString().trim()
            val password = dialogBinding.editWebhookPassword.text.toString().trim()

            if (name.isBlank() || url.isBlank()) {
                Toast.makeText(this, "Name and URL are required", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (url.startsWith("http://")) {
                Toast.makeText(this, "Only HTTPS is allowed", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val finalUrl = if (!url.startsWith("https://")) {
                "https://$url"
            } else {
                url
            }

            val newWebhook = (webhook ?: Webhook(name = name, url = finalUrl)).copy(
                name = name,
                url = finalUrl,
                method = method,
                payload = payload,
                useBasicAuth = useAuth,
                username = username,
                password = password
            )

            val saveWebhook = {
                lifecycleScope.launch {
                    if (isEdit) {
                        db.webhookDao().updateWebhook(newWebhook)
                    } else {
                        db.webhookDao().insertWebhook(newWebhook)
                    }
                }
                dialog.dismiss()
            }
            if (isEdit || settings.webhookDisclaimerAccepted) {
                saveWebhook()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.disclaimer_title)
                    .setMessage(R.string.webhook_disclaimer_message)
                    .setNegativeButton(R.string.disclaimer_reject, null)
                    .setPositiveButton(R.string.disclaimer_accept) { _, _ ->
                        settings.webhookDisclaimerAccepted = true
                        saveWebhook()
                    }
                    .show()
            }
        }
    }

    private fun confirmDeleteWebhook(webhook: Webhook) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_webhook_confirm_title)
            .setMessage(getString(R.string.delete_webhook_confirm_message, webhook.name))
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    db.webhookDao().deleteWebhook(webhook)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private class WebhookAdapter(
        private val onTest: (Webhook) -> Unit,
        private val onEdit: (Webhook) -> Unit,
        private val onDelete: (Webhook) -> Unit
    ) : ListAdapter<Webhook, WebhookAdapter.ViewHolder>(DiffCallback()) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding =
                ItemWebhookBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = getItem(position)
            holder.binding.textWebhookName.text = item.name
            holder.binding.textWebhookUrl.text = item.url
            holder.binding.btnTestWebhook.setOnClickListener { onTest(item) }
            holder.binding.btnEditWebhook.setOnClickListener { onEdit(item) }
            holder.binding.btnDeleteWebhook.setOnClickListener { onDelete(item) }
        }

        class ViewHolder(val binding: ItemWebhookBinding) : RecyclerView.ViewHolder(binding.root)

        private class DiffCallback : DiffUtil.ItemCallback<Webhook>() {
            override fun areItemsTheSame(oldItem: Webhook, newItem: Webhook): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: Webhook, newItem: Webhook): Boolean =
                oldItem == newItem
        }
    }
}
