// GENERATED from contract/examples/*.json (contract 1.1.0). Regenerate when the contract examples change.
package com.invoiceai

object ContractExamples {
    /** contract/examples/error_unsupported_file.json */
    const val errorUnsupportedFile: String = """{
  "error": {
    "code": "unsupported_file_type",
    "message": "File type text/plain is not supported. Upload a PNG, JPEG, WebP image or a PDF.",
    "details": {
      "received": "text/plain",
      "allowed": ["image/png", "image/jpeg", "image/webp", "application/pdf"]
    }
  }
}
"""

    /** contract/examples/invoice_auto_approved.json */
    const val invoiceAutoApproved: String = """{
  "id": "3f6c1d2a-8b4e-4c7a-9f1e-2a5b6c7d8e90",
  "status": "auto_approved",
  "created_at": "2026-12-22T09:30:12Z",
  "updated_at": "2026-12-22T09:30:12Z",
  "approved_at": null,
  "file_name": "sharma_traders_inv_1042.png",
  "mime_type": "image/png",
  "fields": {
    "vendor_name": "Sharma Traders Pvt Ltd",
    "vendor_gstin": "27AAPFU0939F1ZV",
    "invoice_number": "ST/2026/1042",
    "invoice_date": "2026-12-15",
    "currency": "INR",
    "line_items": [
      {"description": "A4 copier paper (ream)", "quantity": 10, "unit_price": 500.0, "amount": 5000.0},
      {"description": "Toner cartridge 88A", "quantity": 2, "unit_price": 1250.0, "amount": 2500.0}
    ],
    "subtotal": 7500.0,
    "tax_total": 1350.0,
    "total": 8850.0
  },
  "field_confidence": {
    "vendor_name": 0.98,
    "vendor_gstin": 0.95,
    "invoice_number": 0.97,
    "invoice_date": 0.96,
    "currency": 0.99,
    "line_items": 0.93,
    "subtotal": 0.97,
    "tax_total": 0.95,
    "total": 0.98
  },
  "issues": [],
  "model": "fake",
  "latency_ms": 42
}
"""

    /** contract/examples/invoice_list.json */
    const val invoiceList: String = """[
  {
    "id": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
    "status": "needs_review",
    "created_at": "2026-12-22T09:41:03Z",
    "updated_at": "2026-12-22T09:41:03Z",
    "approved_at": null,
    "file_name": "blue_ocean_supplies.jpg",
    "mime_type": "image/jpeg",
    "fields": {
      "vendor_name": "Blue Ocean Supplies",
      "vendor_gstin": "29AABCB1234C1Z5",
      "invoice_number": "BOS-0087",
      "invoice_date": "2026-12-01",
      "currency": "INR",
      "line_items": [
        {
          "description": "Office chair",
          "quantity": 3,
          "unit_price": 400.0,
          "amount": 1200.0
        },
        {
          "description": "Desk lamp",
          "quantity": 1,
          "unit_price": 800.0,
          "amount": 800.0
        }
      ],
      "subtotal": 2000.0,
      "tax_total": 360.0,
      "total": 2630.0
    },
    "field_confidence": {
      "vendor_name": 0.94,
      "vendor_gstin": 0.55,
      "invoice_number": 0.9,
      "invoice_date": 0.92,
      "currency": 0.99,
      "line_items": 0.88,
      "subtotal": 0.91,
      "tax_total": 0.9,
      "total": 0.86
    },
    "issues": [
      {
        "field": "total",
        "code": "total_mismatch",
        "message": "subtotal (2000.00) + tax_total (360.00) = 2360.00, but total is 2630.00"
      },
      {
        "field": "vendor_gstin",
        "code": "low_confidence",
        "message": "Model confidence for vendor_gstin is 0.55 (threshold 0.70)"
      }
    ],
    "model": "fake",
    "latency_ms": 57
  },
  {
    "id": "3f6c1d2a-8b4e-4c7a-9f1e-2a5b6c7d8e90",
    "status": "auto_approved",
    "created_at": "2026-12-22T09:30:12Z",
    "updated_at": "2026-12-22T09:30:12Z",
    "approved_at": null,
    "file_name": "sharma_traders_inv_1042.png",
    "mime_type": "image/png",
    "fields": {
      "vendor_name": "Sharma Traders Pvt Ltd",
      "vendor_gstin": "27AAPFU0939F1ZV",
      "invoice_number": "ST/2026/1042",
      "invoice_date": "2026-12-15",
      "currency": "INR",
      "line_items": [
        {
          "description": "A4 copier paper (ream)",
          "quantity": 10,
          "unit_price": 500.0,
          "amount": 5000.0
        },
        {
          "description": "Toner cartridge 88A",
          "quantity": 2,
          "unit_price": 1250.0,
          "amount": 2500.0
        }
      ],
      "subtotal": 7500.0,
      "tax_total": 1350.0,
      "total": 8850.0
    },
    "field_confidence": {
      "vendor_name": 0.98,
      "vendor_gstin": 0.95,
      "invoice_number": 0.97,
      "invoice_date": 0.96,
      "currency": 0.99,
      "line_items": 0.93,
      "subtotal": 0.97,
      "tax_total": 0.95,
      "total": 0.98
    },
    "issues": [],
    "model": "fake",
    "latency_ms": 42
  }
]"""

    /** contract/examples/invoice_needs_review.json */
    const val invoiceNeedsReview: String = """{
  "id": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
  "status": "needs_review",
  "created_at": "2026-12-22T09:41:03Z",
  "updated_at": "2026-12-22T09:41:03Z",
  "approved_at": null,
  "file_name": "blue_ocean_supplies.jpg",
  "mime_type": "image/jpeg",
  "fields": {
    "vendor_name": "Blue Ocean Supplies",
    "vendor_gstin": "29AABCB1234C1Z5",
    "invoice_number": "BOS-0087",
    "invoice_date": "2026-12-01",
    "currency": "INR",
    "line_items": [
      {"description": "Office chair", "quantity": 3, "unit_price": 400.0, "amount": 1200.0},
      {"description": "Desk lamp", "quantity": 1, "unit_price": 800.0, "amount": 800.0}
    ],
    "subtotal": 2000.0,
    "tax_total": 360.0,
    "total": 2630.0
  },
  "field_confidence": {
    "vendor_name": 0.94,
    "vendor_gstin": 0.55,
    "invoice_number": 0.9,
    "invoice_date": 0.92,
    "currency": 0.99,
    "line_items": 0.88,
    "subtotal": 0.91,
    "tax_total": 0.9,
    "total": 0.86
  },
  "issues": [
    {
      "field": "total",
      "code": "total_mismatch",
      "message": "subtotal (2000.00) + tax_total (360.00) = 2360.00, but total is 2630.00"
    },
    {
      "field": "vendor_gstin",
      "code": "low_confidence",
      "message": "Model confidence for vendor_gstin is 0.55 (threshold 0.70)"
    }
  ],
  "model": "fake",
  "latency_ms": 57
}
"""

    /** contract/examples/patch_request.json */
    const val patchRequest: String = """{
  "fields": {
    "total": 2360.0,
    "vendor_gstin": "29AABCB1234C1Z5"
  }
}
"""

    /** contract/examples/stats.json */
    const val stats: String = """{
  "invoice_count": 12,
  "by_status": {"auto_approved": 7, "needs_review": 3, "approved": 2},
  "totals_by_currency": [
    {"currency": "INR", "total": 184250.5, "invoice_count": 11},
    {"currency": "USD", "total": 1200.0, "invoice_count": 1}
  ],
  "avg_latency_ms": 2840.5,
  "latest_eval": {
    "run_at": "2026-12-22T08:00:00Z",
    "model": "gemini-flash",
    "invoice_count": 20,
    "field_accuracy": 0.93,
    "line_item_f1": 0.89,
    "routing_accuracy": 0.95
  }
}
"""

}
