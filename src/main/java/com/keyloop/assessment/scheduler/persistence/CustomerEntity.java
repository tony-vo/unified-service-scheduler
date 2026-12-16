package com.keyloop.assessment.scheduler.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** Reference copy of a customer mastered in the CRM (assumption A7). Personal data never reaches the logs. */
@Entity
@Table(name = "customer")
public class CustomerEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    private String email;

    private String phone;

    protected CustomerEntity() {
    }

    public UUID getId() {
        return id;
    }
}
