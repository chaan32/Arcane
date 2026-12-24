package com.arcane.Arcane.web.Reaction;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "reaction_claim")
class ReactionClaim {
    @Id
    @Column(name = "claim_key", length = 96)
    private String key;

    protected ReactionClaim() {}
}
