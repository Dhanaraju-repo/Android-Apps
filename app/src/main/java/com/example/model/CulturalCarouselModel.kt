package com.example.model

import com.google.firebase.firestore.IgnoreExtraProperties
import java.util.UUID

/**
 * Domain and Firestore model for Andhra Pradesh Cultural Carousel slides.
 * Dynamic and customizable by Admins in real-time.
 */
@IgnoreExtraProperties
data class CulturalCarouselItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val teluguTitle: String = "",
    val subtitle: String = "",
    val badgeText: String = "ANDHRA HERITAGE",
    val tag: String = "Culture",
    val imageUrl: String = "",
    val appId: String = "",
    val description: String = "",
    val orderIndex: Int = 0,
    val isEnabled: Boolean = true,
    val fallbackGradientStart: Long = 0xFF0F172A,
    val fallbackGradientEnd: Long = 0xFF1E293B,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        fun getDefaultCulturalItems(): List<CulturalCarouselItem> = listOf(
            CulturalCarouselItem(
                id = "taj-mahal-01",
                title = "Taj Mahal, Agra",
                subtitle = "Iconic Marble Mausoleum • Uttar Pradesh",
                badgeText = "WORLD HERITAGE",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1564507592333-c60657eea523?q=80&w=1200&auto=format&fit=crop",
                description = "The immortal symbol of love, this white marble masterpiece is a global icon of Mughal architecture.",
                orderIndex = 1,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "hampi-02",
                title = "Hampi Ruins, Karnataka",
                subtitle = "Vijayanagara Capital Marvels • UNESCO World Heritage",
                badgeText = "HISTORIC RUINS",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1609766857041-ed402ea8069a?q=80&w=1200&auto=format&fit=crop",
                description = "The dramatic boulder-strewn landscape of the former Vijayanagara empire, featuring intricate temple architecture.",
                orderIndex = 2,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "konark-03",
                title = "Konark Sun Temple, Odisha",
                subtitle = "13th Century Chariot Architecture • UNESCO World Heritage",
                badgeText = "ARCHITECTURAL MARVEL",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1600100397608-f010f443c5b5?q=80&w=1200&auto=format&fit=crop",
                description = "A colossal temple built in the form of a chariot for the Sun God, adorned with sophisticated stone carvings.",
                orderIndex = 3,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "meenakshi-04",
                title = "Meenakshi Amman Temple, Tamil Nadu",
                subtitle = "Vibrant Towering Gopurams • Madurai",
                badgeText = "SACRED HERITAGE",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1582510003544-4d00b7f74220?q=80&w=1200&auto=format&fit=crop",
                description = "An architectural masterpiece in Madurai, famous for its towering and elaborately painted gopurams.",
                orderIndex = 4,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "varanasi-05",
                title = "Varanasi Ghats, Uttar Pradesh",
                subtitle = "Eternal Riverside Spiritual Hub • Ganges",
                badgeText = "SPIRITUAL HERITAGE",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1561361513-2d000a50f0dc?q=80&w=1200&auto=format&fit=crop",
                description = "One of the world's oldest living cities, where ancient traditions blend with the flowing waters of the sacred Ganges.",
                orderIndex = 5,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "amber-fort-06",
                title = "Amber Fort, Rajasthan",
                subtitle = "Royal Rajput Grandeur • Jaipur",
                badgeText = "ROYAL HERITAGE",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1599639455325-a1309f3e46c7?q=80&w=1200&auto=format&fit=crop",
                description = "A magnificent hill fort showcasing classic Rajput architecture, panoramic views, and opulent interiors.",
                orderIndex = 6,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "ajanta-ellora-07",
                title = "Ajanta & Ellora Caves, Maharashtra",
                subtitle = "Ancient Rock-Cut Caves • UNESCO World Heritage",
                badgeText = "CAVE ART",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1589578527966-fdac0f44566c?q=80&w=1200&auto=format&fit=crop",
                description = "Centuries-old rock-cut cave complexes displaying exquisite Buddhist and Jain artistry and mural paintings.",
                orderIndex = 7,
                isEnabled = true
            ),
            CulturalCarouselItem(
                id = "brihadeeswarar-08",
                title = "Brihadeeswarar Temple, Tamil Nadu",
                subtitle = "Grand Chola Architecture • Thanjavur",
                badgeText = "CHOLA HERITAGE",
                tag = "Heritage",
                imageUrl = "https://images.unsplash.com/photo-1621416894569-0f39ed31d247?q=80&w=1200&auto=format&fit=crop",
                description = "A supreme example of Chola temple architecture, renowned for its massive monolithic vimana and intricate sculptures.",
                orderIndex = 8,
                isEnabled = true
            )
        )
    }
}
