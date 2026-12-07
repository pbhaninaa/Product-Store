<template>
  <div>
    <v-alert v-if="error" type="error" dense outlined class="mb-4 rounded-lg" dismissible @input="error = ''">{{ error }}</v-alert>
    <v-row>
      <v-col cols="12" md="5">
        <v-card class="admin-card pa-4" elevation="3" rounded="xl">
          <div class="card-label mb-3">Platform contact</div>
          <p class="text-body-2 mb-1"><strong>Email:</strong> {{ contact.supportEmail || 'Not set' }}</p>
          <p class="text-body-2 mb-1"><strong>Phone:</strong> {{ contact.supportPhone || 'Not set' }}</p>
          <p class="text-body-2 mb-1"><strong>WhatsApp:</strong> {{ contact.whatsapp || 'Not set' }}</p>
          <p class="text-body-2 mb-1"><strong>Hours:</strong> {{ contact.hoursText || 'Not set' }}</p>
          <p v-if="contact.notes" class="text-caption text--secondary mt-3 mb-0">{{ contact.notes }}</p>
        </v-card>
      </v-col>
      <v-col cols="12" md="7">
        <v-card v-if="supportTicketsEnabled" class="admin-card pa-4" elevation="3" rounded="xl">
          <div class="card-label mb-3">Open a ticket</div>
          <v-form ref="ticketForm" @submit.prevent>
            <v-text-field
              v-model="subject"
              outlined
              dense
              label="Title *"
              counter="200"
              :rules="ticketRules.subject"
              class="mb-3"
            />
            <v-select
              v-model="category"
              :items="categories"
              outlined
              dense
              label="Topic"
              class="mb-3"
            />
            <v-select
              v-model="priority"
              :items="priorities"
              item-text="text"
              item-value="value"
              outlined
              dense
              label="Priority"
              class="mb-3"
            />
            <v-text-field v-model="contactName" outlined dense label="Your name" class="mb-3" />
            <v-text-field v-model="contactEmail" outlined dense label="Email" type="email" class="mb-3" />
            <v-text-field v-model="contactPhone" outlined dense label="Phone" type="tel" class="mb-3" />
            <v-textarea
              v-model="body"
              outlined
              dense
              label="Description *"
              rows="4"
              counter="4000"
              :rules="ticketRules.body"
              class="mb-3"
            />
          </v-form>
          <v-btn color="primary" class="text-none font-weight-bold" :loading="sending" @click="send">
            Send ticket
          </v-btn>
        </v-card>
        <v-card v-if="supportTicketsEnabled" class="admin-card pa-4 mt-4" elevation="3" rounded="xl">
          <div class="card-label mb-3">Your tickets</div>
          <v-simple-table dense>
            <thead>
              <tr>
                <th>Title</th>
                <th>Topic</th>
                <th>Priority</th>
                <th>Phone</th>
                <th>Status</th>
                <th>Created</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="t in tickets" :key="t.id">
                <td>{{ t.subject }}</td>
                <td>{{ t.category || 'General' }}</td>
                <td>{{ t.priority || 'MEDIUM' }}</td>
                <td>{{ t.contactPhone || '—' }}</td>
                <td>{{ ticketStatusLabel(t.status) }}</td>
                <td>{{ formatDateTime(t.createdAt) }}</td>
              </tr>
              <tr v-if="!tickets.length">
                <td colspan="6" class="text--secondary">No tickets yet.</td>
              </tr>
            </tbody>
          </v-simple-table>
        </v-card>
      </v-col>
    </v-row>
  </div>
</template>

<script>
import { apiFetch } from '@/services/api'
import { requireMerchantSlugForApi } from '@/services/auth'
import { LIMITS, rules, validateForm } from '@/utils/validation'
import { formatDateTime, ticketStatusLabel } from '@/utils/displayLabels'

export default {
  name: 'AdminHelpView',
  data() {
    return {
      error: '',
      contact: {},
      supportTicketsEnabled: true,
      tickets: [],
      subject: '',
      body: '',
      category: 'General',
      priority: 'MEDIUM',
      contactName: '',
      contactEmail: '',
      contactPhone: '',
      categories: ['General', 'Account', 'Billing', 'Orders', 'Bookings', 'Technical issue', 'Other'],
      priorities: [
        { text: 'Low', value: 'LOW' },
        { text: 'Medium', value: 'MEDIUM' },
        { text: 'High', value: 'HIGH' },
        { text: 'Urgent', value: 'URGENT' }
      ],
      sending: false,
      ticketRules: {
        subject: [rules.required('Subject'), rules.maxLength(LIMITS.TITLE_MAX, 'Subject')],
        body: [rules.required('Message'), rules.maxLength(LIMITS.TICKET_BODY_MAX, 'Message')]
      }
    }
  },
  created() {
    this.load()
  },
  methods: {
    formatDateTime,
    ticketStatusLabel,
    base() {
      const slug = requireMerchantSlugForApi(this.$route)
      return `/api/m/${encodeURIComponent(slug)}/admin/help`
    },
    async load() {
      this.error = ''
      try {
        const [c, t] = await Promise.all([
          apiFetch(`${this.base()}/contact`, { auth: true }),
          apiFetch(`${this.base()}/tickets`, { auth: true })
        ])
        this.contact = c || {}
        this.supportTicketsEnabled = c == null || c.supportTicketsEnabled !== false
        this.tickets = (t && t.tickets) || []
      } catch (e) {
        this.error = (e && e.message) || 'Failed to load help'
      }
    },
    async send() {
      if (!validateForm(this.$refs.ticketForm)) return
      this.sending = true
      this.error = ''
      try {
        await apiFetch(`${this.base()}/tickets`, {
          method: 'POST',
          auth: true,
          json: {
            subject: this.subject,
            body: this.body,
            category: this.category,
            priority: this.priority,
            contactName: this.contactName,
            contactEmail: this.contactEmail,
            contactPhone: this.contactPhone
          }
        })
        this.subject = ''
        this.body = ''
        this.category = 'General'
        this.priority = 'MEDIUM'
        this.contactPhone = ''
        if (this.$refs.ticketForm) this.$refs.ticketForm.resetValidation()
        await this.load()
      } catch (e) {
        this.error = (e && e.message) || 'Could not send ticket'
      } finally {
        this.sending = false
      }
    }
  }
}
</script>
