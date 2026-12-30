package com.lifeloop.entity;

import com.lifeloop.enums.FinancialCategoryType;
import jakarta.persistence.*;

@Entity
@Table(name = "financial_categories")
public class FinancialCategory extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private User owner;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "category_type", nullable = false, length = 20)
    private FinancialCategoryType categoryType;

    @Column(name = "built_in", nullable = false)
    private boolean builtIn = false;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public FinancialCategoryType getCategoryType() { return categoryType; }
    public void setCategoryType(FinancialCategoryType categoryType) { this.categoryType = categoryType; }
    public boolean isBuiltIn() { return builtIn; }
    public void setBuiltIn(boolean builtIn) { this.builtIn = builtIn; }
}
