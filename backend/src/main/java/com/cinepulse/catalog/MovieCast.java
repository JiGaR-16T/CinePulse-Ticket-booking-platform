package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "movie_cast")
public class MovieCast {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "movie_id", nullable = false)
    private Movie movie;

    @Column(name = "person_name", nullable = false, length = 120)
    private String personName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role_type", nullable = false, length = 24)
    private CastRoleType roleType;

    @Column(name = "character_name", length = 120)
    private String characterName;

    @Column(name = "display_order", nullable = false)
    private Integer displayOrder;

    @Column(name = "photo_url", columnDefinition = "text")
    private String photoUrl;

    protected MovieCast() {
    }

    public MovieCast(
            Movie movie,
            String personName,
            CastRoleType roleType,
            String characterName,
            Integer displayOrder
    ) {
        this(movie, personName, roleType, characterName, displayOrder, null);
    }

    public MovieCast(
            Movie movie,
            String personName,
            CastRoleType roleType,
            String characterName,
            Integer displayOrder,
            String photoUrl
    ) {
        this.movie = movie;
        this.personName = personName;
        this.roleType = roleType;
        this.characterName = characterName;
        this.displayOrder = displayOrder;
        this.photoUrl = photoUrl;
    }

    public Long getId() {
        return id;
    }

    public Movie getMovie() {
        return movie;
    }

    public String getPersonName() {
        return personName;
    }

    public CastRoleType getRoleType() {
        return roleType;
    }

    public String getCharacterName() {
        return characterName;
    }

    public Integer getDisplayOrder() {
        return displayOrder;
    }

    public String getPhotoUrl() {
        return photoUrl;
    }
}
