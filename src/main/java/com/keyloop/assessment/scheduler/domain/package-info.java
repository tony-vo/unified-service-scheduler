/**
 * The scheduling domain: time slots, opening hours, availability, allocation and the booking rules.
 *
 * <p>Everything here is plain Java with no Spring, JPA or HTTP types, so the rules that decide whether a booking
 * can happen are unit-tested without a database or a web server.
 */
package com.keyloop.assessment.scheduler.domain;
