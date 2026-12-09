package com.devflow.task.repository;

import com.devflow.task.domain.TaskComment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TaskCommentRepository extends JpaRepository<TaskComment, UUID> {

    @EntityGraph(attributePaths = {"author"})
    List<TaskComment> findByTaskIdOrderByCreatedAtAsc(UUID taskId);

    @Query("select c.task.id, count(c) from TaskComment c where c.task.id in :taskIds group by c.task.id")
    List<Object[]> countByTaskIds(@Param("taskIds") Collection<UUID> taskIds);
}
