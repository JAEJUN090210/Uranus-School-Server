package com.uranus.school.change;

import java.util.UUID;

/** 교사. 동명이인이면 이름 뒤에 구분하는 말이 붙는다. */
public record Person(UUID id, String name) {
}
