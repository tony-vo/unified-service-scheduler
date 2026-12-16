package com.keyloop.assessment.scheduler.persistence;

import com.keyloop.assessment.scheduler.domain.Dealership;
import com.keyloop.assessment.scheduler.domain.OpeningHours;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "dealership")
public class DealershipEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(name = "time_zone", nullable = false)
    private String timeZone;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "opening_hours", joinColumns = @JoinColumn(name = "dealership_id"))
    private Set<OpeningHoursEntry> openingHours = new HashSet<>();

    protected DealershipEntity() {
    }

    public UUID getId() {
        return id;
    }

    public Dealership toDomain() {
        Map<DayOfWeek, OpeningHours.DailyHours> weekly = new EnumMap<>(DayOfWeek.class);
        for (OpeningHoursEntry entry : openingHours) {
            weekly.put(DayOfWeek.of(entry.getDayOfWeek()),
                    new OpeningHours.DailyHours(entry.getOpensAt(), entry.getClosesAt()));
        }
        return new Dealership(id, name, new OpeningHours(ZoneId.of(timeZone), weekly));
    }
}
