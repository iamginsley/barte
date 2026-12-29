package com.iamginsley.barte.design

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalBar
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import com.iamginsley.barte.core.model.ExpenseIcon
import com.iamginsley.barte.core.model.GroupEvent.Kind

val ExpenseIcon.vector: ImageVector
    get() = when (this) {
        ExpenseIcon.Dog -> Icons.Filled.Pets
        ExpenseIcon.Food -> Icons.Filled.Restaurant
        ExpenseIcon.Drinks -> Icons.Filled.LocalBar
        ExpenseIcon.Coffee -> Icons.Filled.LocalCafe
        ExpenseIcon.Groceries -> Icons.Filled.ShoppingCart
        ExpenseIcon.Car -> Icons.Filled.DirectionsCar
        ExpenseIcon.Ski -> Icons.Filled.DownhillSkiing
        ExpenseIcon.Fuel -> Icons.Filled.LocalGasStation
        ExpenseIcon.Transit -> Icons.Filled.Tram
        ExpenseIcon.Flight -> Icons.Filled.Flight
        ExpenseIcon.Bed -> Icons.Filled.Hotel
        ExpenseIcon.House -> Icons.Filled.Home
        ExpenseIcon.Power -> Icons.Filled.Bolt
        ExpenseIcon.Internet -> Icons.Filled.Wifi
        ExpenseIcon.Film -> Icons.Filled.Movie
        ExpenseIcon.Ticket -> Icons.Filled.ConfirmationNumber
        ExpenseIcon.Gift -> Icons.Filled.CardGiftcard
        ExpenseIcon.Cleaning -> Icons.Filled.CleaningServices
        ExpenseIcon.Health -> Icons.Filled.MedicalServices
        ExpenseIcon.Other -> Icons.Filled.CreditCard
        ExpenseIcon.Settlement -> Icons.AutoMirrored.Filled.CompareArrows
    }

val Kind.vector: ImageVector
    get() = when (this) {
        Kind.ExpenseAdded, Kind.MemberAdded -> Icons.Filled.Add
        Kind.ExpenseChanged, Kind.GroupUpdated, Kind.MemberRenamed, Kind.Unknown -> Icons.Filled.Edit
        Kind.ExpenseDeleted, Kind.SettlementDeleted -> Icons.Filled.Delete
        Kind.SettlementAdded -> Icons.AutoMirrored.Filled.CompareArrows
        Kind.GroupClosed -> Icons.Filled.Check
        Kind.GroupReopened -> Icons.AutoMirrored.Filled.Undo
        Kind.MemberRemoved -> Icons.Filled.PersonRemove
        Kind.MemberJoined -> Icons.Filled.PersonAdd
        Kind.MemberLeft -> Icons.AutoMirrored.Filled.Logout
    }
