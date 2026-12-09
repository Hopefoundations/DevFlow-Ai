package com.devflow.task.repository;

import com.devflow.task.domain.TaskGithubLink;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TaskGithubLinkRepository extends JpaRepository<TaskGithubLink, UUID> {

    List<TaskGithubLink> findByTaskIdInOrderByCreatedAtAsc(Collection<UUID> taskIds);

    boolean existsByTaskIdAndRepositoryFullNameAndLinkTypeAndNumber(UUID taskId, String repo,
                                                                     TaskGithubLink.LinkType type, int number);
}
