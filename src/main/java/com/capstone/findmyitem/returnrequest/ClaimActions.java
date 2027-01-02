package com.capstone.findmyitem.returnrequest;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.auth.service.AuthorizationService;
import com.capstone.findmyitem.common.db.Database;
import com.capstone.findmyitem.common.domain.ReturnRequestStatus;
import com.capstone.findmyitem.common.error.BusinessException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Never hold an outer transaction or locks while invoking the self-committing v3.3 routines. */
@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class ClaimActions {
    private final AuthorizationService auth;
    private final Database database;
    private final ClaimProcedures sql;
    private final LocalHandover local;
    private final ClaimLimits limits;

    public ClaimActions(AuthorizationService auth, Database database, ClaimProcedures sql,
                        LocalHandover local, ClaimLimits limits) {
        this.auth = auth;
        this.database = database;
        this.sql = sql;
        this.local = local;
        this.limits = limits;
    }

    public record Release(@NotBlank @Size(max=500) String reason) {}

    public Claims.Result complete(long requestId, long actor, Claims.Decision decision) {
        auth.requireAdmin(actor);
        if (!decision.confirmed() || decision.recipientId() == null)
            throw new BusinessException(INVALID_INPUT, "수령 회원과 실물 전달 여부를 확인해 주세요.");
        long recipient = decision.recipientId();
        if (actor == recipient) throw new BusinessException(FORBIDDEN, "본인 신청은 다른 관리자가 처리해야 해요.");
        // Both implementations compare the confirmed recipient with the approved requester under lock.
        if (database.mysql()) sql.complete(requestId, actor, recipient);
        else local.complete(requestId, actor, recipient);
        return new Claims.Result(requestId, ReturnRequestStatus.COMPLETED);
    }

    public void release(long userId, long actor, Release request) {
        auth.requireAdmin(actor);
        if (actor == userId) throw new BusinessException(FORBIDDEN, "본인의 신청 제한은 해제할 수 없어요.");
        var reason = request.reason().strip();
        if (reason.isBlank()) throw new BusinessException(INVALID_INPUT);
        if (database.mysql()) sql.release(userId, actor, reason);
        else limits.release(userId, actor, reason);
    }
}
