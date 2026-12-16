package com.forgeai.project.application.service;

import com.forgeai.project.presentation.dto.ProjectBoardEvent;

public interface ProjectBoardEventPublisher {
    void publishFanout(ProjectBoardEvent event);
}
