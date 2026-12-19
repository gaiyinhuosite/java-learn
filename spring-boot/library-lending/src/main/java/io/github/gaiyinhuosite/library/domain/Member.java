package io.github.gaiyinhuosite.library.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "members")
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 16)
    private String memberNo;

    @Column(nullable = false, length = 40)
    private String name;

    @Column(nullable = false)
    private int maxLoans;

    protected Member() {}

    public Member(String memberNo, String name, int maxLoans) {
        this.memberNo = memberNo;
        this.name = name;
        this.maxLoans = maxLoans;
    }

    public Long getId() {
        return id;
    }

    public String getMemberNo() {
        return memberNo;
    }

    public String getName() {
        return name;
    }

    public int getMaxLoans() {
        return maxLoans;
    }
}
