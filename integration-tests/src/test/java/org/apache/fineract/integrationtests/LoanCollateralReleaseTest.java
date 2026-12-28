/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.integrationtests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import org.apache.fineract.client.models.PostLoansRequestCollateralData;
import org.apache.fineract.integrationtests.client.feign.FeignLoanTestBase;
import org.apache.fineract.integrationtests.client.feign.helpers.FeignCollateralHelper;
import org.apache.fineract.integrationtests.client.feign.modules.LoanRequestBuilders;
import org.apache.fineract.integrationtests.common.FineractFeignClientHelper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class LoanCollateralReleaseTest extends FeignLoanTestBase {

    private static final String DISBURSEMENT_DATE = "01 January 2024";
    private static final String TRANSACTION_DATE = "15 January 2024";
    private static final double PRINCIPAL = 1000.0;
    private static final BigDecimal OWNED_QUANTITY = BigDecimal.TEN;

    private static FeignCollateralHelper collateralHelper;

    @BeforeAll
    public static void setupCollateralHelper() {
        collateralHelper = new FeignCollateralHelper(FineractFeignClientHelper.getFineractFeignClient());
    }

    @Test
    public void collateralIsReturnedOnceWhenFinalRepaymentIsUndoneAndRepeated() {
        runAt(TRANSACTION_DATE, () -> {
            final Long clientId = createClient();
            final Long clientCollateralId = createOwnedCollateral(clientId);
            final Long loanId = disburseLoanPledgingAllCollateral(clientId, clientCollateralId);

            final Long repaymentId = addRepaymentForLoan(loanId, PRINCIPAL, TRANSACTION_DATE);
            verifyLoanStatus(loanId, LoanStatus.CLOSED_OBLIGATIONS_MET);
            verifyAvailableQuantity(clientId, clientCollateralId, OWNED_QUANTITY, "after the loan is repaid");

            undoRepayment(loanId, repaymentId, TRANSACTION_DATE);
            verifyLoanStatus(loanId, LoanStatus.ACTIVE);

            addRepaymentForLoan(loanId, PRINCIPAL, TRANSACTION_DATE);
            verifyLoanStatus(loanId, LoanStatus.CLOSED_OBLIGATIONS_MET);
            verifyAvailableQuantity(clientId, clientCollateralId, OWNED_QUANTITY, "after the loan is repaid a second time");
        });
    }

    @Test
    public void collateralIsReturnedOnceWhenWrittenOffLoanReceivesSeveralRecoveryPayments() {
        runAt(TRANSACTION_DATE, () -> {
            final Long clientId = createClient();
            final Long clientCollateralId = createOwnedCollateral(clientId);
            final Long loanId = disburseLoanPledgingAllCollateral(clientId, clientCollateralId);

            writeOffLoan(loanId, TRANSACTION_DATE);
            verifyLoanStatus(loanId, LoanStatus.CLOSED_WRITTEN_OFF);

            for (int payment = 1; payment <= 3; payment++) {
                transactionHelper.makeRecoveryPayment(loanId, LoanRequestBuilders.repayLoan(100.0, TRANSACTION_DATE));
                verifyLoanStatus(loanId, LoanStatus.CLOSED_WRITTEN_OFF);
            }
            verifyAvailableQuantity(clientId, clientCollateralId, OWNED_QUANTITY, "after three recovery payments");
        });
    }

    private Long createOwnedCollateral(final Long clientId) {
        final Long collateralId = collateralHelper.createCollateralProduct().getResourceId();
        final Long clientCollateralId = collateralHelper.createClientCollateral(clientId, collateralId).getResourceId();
        collateralHelper.updateClientCollateralQuantity(clientId, clientCollateralId, OWNED_QUANTITY);
        verifyAvailableQuantity(clientId, clientCollateralId, OWNED_QUANTITY, "before the loan application");
        return clientCollateralId;
    }

    private Long disburseLoanPledgingAllCollateral(final Long clientId, final Long clientCollateralId) {
        final Long loanProductId = createLoanProduct(onePeriod30DaysNoInterest());
        final Long loanId = applyForLoan(LoanRequestBuilders.applyLoan(clientId, loanProductId, DISBURSEMENT_DATE, PRINCIPAL, 1)
                .collateral(List.of(new PostLoansRequestCollateralData().clientCollateralId(clientCollateralId).quantity(OWNED_QUANTITY))));
        verifyAvailableQuantity(clientId, clientCollateralId, BigDecimal.ZERO, "after the loan application");

        approveLoan(loanId, approveLoanRequest(PRINCIPAL, DISBURSEMENT_DATE));
        disburseLoan(loanId, DISBURSEMENT_DATE, PRINCIPAL);
        verifyLoanStatus(loanId, LoanStatus.ACTIVE);
        return loanId;
    }

    private void verifyAvailableQuantity(final Long clientId, final Long clientCollateralId, final BigDecimal expected, final String when) {
        final BigDecimal actual = ok(
                () -> fineractClient().clientCollateralManagement().getClientCollateralData(clientId, clientCollateralId)).getQuantity();
        assertEquals(0, expected.compareTo(actual),
                "Available client collateral " + when + " should be " + expected + " but was " + actual);
    }
}
