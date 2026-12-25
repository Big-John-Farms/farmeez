package com.farmos.mobile.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * G22 (SRP A2.2): a documented treatment withholding on an item, matching the Hub
 * treatment_hold sync entity (H15). Dates are ISO yyyy-MM-dd strings like the Hub wire
 * payload; releaseDate null means the date is unknown ("not yet"), never guessed.
 * releasedAt is set only from the Hub (a phone can never release a hold).
 */
@Entity(
    tableName = "treatment_holds",
    indices = [Index(value = ["assetId"], name = "index_treatment_holds_assetId")]
)
data class TreatmentHoldEntity(
    @PrimaryKey val id: String,
    val assetId: String,
    val productName: String,
    val reason: String,
    val outputType: String,
    val treatedOn: String,
    val releaseDate: String? = null,
    val releaseSource: String,
    val note: String? = null,
    val releasedAt: String? = null,
    val rev: Long? = null,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    val deletedAt: Long? = null
)
