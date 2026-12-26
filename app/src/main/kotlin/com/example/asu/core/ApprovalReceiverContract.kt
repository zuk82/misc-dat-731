package com.example.asu.core

/** Stable Android broadcast contract shared by approval notification and receiver adapters. */
object ApprovalReceiverContract {
    const val RECEIVER_CLASS_NAME = "com.example.asu.integration.ActionApprovalReceiver"
    const val ACTION_APPROVE = "com.example.asu.ACTION_APPROVE"
    const val ACTION_REJECT = "com.example.asu.ACTION_REJECT"
    const val EXTRA_REQUEST_ID = "extra_request_id"
}
